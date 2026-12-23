package app.expenser.domain

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.Deflater
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The ways a PDF can be stored. Every file here is made up. */
class PdfFileTest {
    private val statement = TestPdf().table("40 90 140 >520", """
        =Statement Period Dec 10, 2025 - Jan 9, 2026
        Previous balance|||200.00
        New balance|||75.00
        Minimum payment|||10.00
        Trans Date|Post Date|Description|Amount
        Dec 12|Dec 13|CAFÉ (ÉRABLE)|60.00
        Jan 2|Jan 2|PAYMENT THANK YOU|-200.00
        Jan 4|Jan 4|BOOKSHOP|15.00
    """)
    private val content = statement.contents().single()

    private fun textOf(bytes: ByteArray) = PdfLines.of(PdfText.read(bytes)).joinToString("\n") { it.text }

    private fun check(bytes: ByteArray, name: String) {
        // To look at the same files with another program.
        System.getenv("PDF_SAMPLES")?.let { java.io.File(it, "$name.pdf").writeBytes(bytes) }
        val file = assertIs<ImportReady>(ImportFile.read(bytes), name).file
        assertEquals("60.00 CAFÉ (ÉRABLE), 200.00 PAYMENT THANK YOU, 15.00 BOOKSHOP", file.rows().joinToString { "${it.cents / 100}.00 ${it.description}" }, name)
        assertEquals(0, file.offBy, name)
    }

    private fun latin(bytes: ByteArray) = bytes.toString(Charsets.ISO_8859_1)
    private fun latin(text: String) = text.toByteArray(Charsets.ISO_8859_1)

    private fun objects(stream: String, more: String = "", font: String = TestPdf.FONT, page: String = "") = listOf(
        "<< /Type /Catalog /Pages 2 0 R >>",
        "<< /Type /Pages /Count 1 /MediaBox [0 0 612 792] /Resources << /Font << /F1 3 0 R >> >> /Kids [4 0 R] >>",
        font,
        "<< /Type /Page /Parent 2 0 R /Contents 5 0 R $page >>",
        TestPdf.stream(stream, more),
    )

    private fun deflate(data: ByteArray): ByteArray {
        val deflater = Deflater()
        deflater.setInput(data)
        deflater.finish()
        val buffer = ByteArray(data.size + 100)
        return buffer.copyOf(deflater.deflate(buffer))
    }

    // Compression

    private fun ascii85(data: ByteArray) = data.toList().chunked(4).joinToString("") { part ->
        var value = (0..3).fold(0L) { sum, i -> sum * 256 + (part.getOrElse(i) { 0 }.toInt() and 0xFF) }
        if (value == 0L && part.size == 4) "z" else {
            val out = CharArray(5)
            for (i in 4 downTo 0) { out[i] = '!' + (value % 85).toInt(); value /= 85 }
            out.concatToString(0, part.size + 1)
        }
    } + "~>"

    /** With a real table, so that longer codes are used too. */
    private fun lzw(data: ByteArray, early: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var held = 0L
        var bits = 0
        var size = 9
        fun put(code: Int) {
            held = held shl size or code.toLong()
            bits += size
            while (bits >= 8) { out.write((held shr (bits - 8)).toInt() and 0xFF); bits -= 8 }
        }
        val table = HashMap<String, Int>()
        fun clear() { put(256); table.clear(); for (i in 0..255) table[i.toChar().toString()] = i; size = 9 }
        clear()
        var next = 258
        var last = ""
        latin(data).forEach { c ->
            if (last + c in table) last += c else {
                put(table.getValue(last))
                table[last + c] = next++
                if (next + early > 1 shl size) size++
                if (next > 4090) { clear(); next = 258 }
                last = c.toString()
            }
        }
        put(table.getValue(last))
        next++
        if (next + early > 1 shl size) size++
        put(257)
        if (bits > 0) out.write((held shl (8 - bits)).toInt() and 0xFF)
        return out.toByteArray()
    }

    private fun runLength(data: ByteArray): ByteArray = data.toList().chunked(100).flatMap { listOf((it.size - 1).toByte()) + it }.toByteArray() + 128.toByte()

    @Test
    fun compressedPages() {
        val data = latin(content)
        // Long enough for every size of code.
        val long = latin("% " + (1..4000).joinToString(" ") { (it * 7919 % 10007).toString() } + "\n") + data
        check(TestPdf.build(objects(latin(deflate(data)), "/Filter /FlateDecode")), "flate")
        check(TestPdf.build(objects(ascii85(deflate(data)), "/Filter [/ASCII85Decode /FlateDecode]")), "ascii85")
        check(TestPdf.build(objects(data.joinToString("") { "%02x".format(it) } + ">", "/Filter /AHx")), "hex")
        check(TestPdf.build(objects(latin(runLength(data)), "/Filter /RunLengthDecode")), "runlength")
        check(TestPdf.build(objects(latin(lzw(long, 1)), "/Filter /LZWDecode")), "lzw")
        check(TestPdf.build(objects(latin(lzw(long, 0)), "/Filter /LZWDecode /DecodeParms << /EarlyChange 0 >>")), "lzw0")
    }

    /** Objects inside a compressed stream, found through a table that is compressed as well. */
    @Test
    fun packedObjects() {
        val inner = objects("").dropLast(1).map { it }
        val places = StringBuilder()
        val body = StringBuilder()
        inner.forEachIndexed { i, o -> places.append("${i + 1} ${body.length} "); body.append(o).append('\n') }
        val out = StringBuilder("%PDF-1.5\n")
        val contentAt = out.length
        out.append("5 0 obj\n").append(TestPdf.stream(latin(deflate(latin(content))), "/Filter /FlateDecode")).append("\nendobj\n")
        val packAt = out.length
        out.append("6 0 obj\n").append(TestPdf.stream(latin(deflate(latin("$places$body"))), "/Type /ObjStm /N 4 /First ${places.length} /Filter /FlateDecode")).append("\nendobj\n")
        val tableAt = out.length
        val rows = listOf(listOf(0, 0, 0)) + (0..3).map { listOf(2, 6, it) } + listOf(listOf(1, contentAt, 0), listOf(1, packAt, 0), listOf(1, tableAt, 0))
        val table = rows.map { (a, b, c) -> byteArrayOf(a.toByte(), (b shr 8).toByte(), b.toByte(), c.toByte()) }
        // Every row as the difference with the one above.
        val differences = table.flatMapIndexed { i, row -> listOf(2.toByte()) + row.indices.map { (row[it] - (table.getOrNull(i - 1)?.get(it) ?: 0)).toByte() } }.toByteArray()
        out.append("7 0 obj\n").append(TestPdf.stream(latin(deflate(differences)), "/Type /XRef /Size 8 /W [1 2 1] /Root 1 0 R /Filter /FlateDecode /DecodeParms << /Predictor 12 /Columns 4 >>")).append("\nendobj\nstartxref\n$tableAt\n%%EOF\n")
        check(latin(out.toString()), "packed")
        // Also when the table cannot be found.
        check(latin(out.toString().replace("startxref\n$tableAt", "startxref\n99999")), "packed-lost")
    }

    @Test
    fun damagedFiles() {
        val good = latin(TestPdf.build(objects(content)))
        check(latin("some text before\n$good"), "shifted")
        check(latin(good.substringBefore("xref\n0")), "no-table")
        check(latin(good.replace(Regex("startxref\n\\d+"), "startxref\n3")), "wrong-start")
        check(latin(good.replace("/Length ${content.length}", "/Length 12")), "wrong-length")
        check(latin(good.replace("/Length ${content.length}", "/Length 9 0 R")), "missing-length")
        check(latin(good.replace("\n", "\r\n")), "windows-lines")
        // Half of the file is gone: no error, only fewer lines.
        assertTrue(textOf(latin(good.take(good.length / 2))).startsWith("Statement Period"))
        // A newer version of the page, added at the end.
        val added = "$good\n5 0 obj\n${TestPdf.stream(content.replace("BOOKSHOP", "BOOKSTORE"))}\nendobj\n"
        val table = added.length
        val updated = "${added}xref\n5 1\n${"%010d".format(good.length + 1)} 00000 n \ntrailer\n<< /Size 6 /Root 1 0 R /Prev ${good.substringAfter("startxref\n").substringBefore("\n")} >>\nstartxref\n$table\n%%EOF"
        assertTrue("BOOKSTORE" in textOf(latin(updated)) && "BOOKSHOP" !in textOf(latin(updated)))
    }

    /** What other programs read without a word. */
    @Test
    fun smallMistakes() {
        val packed = deflate(latin(content))
        // The last bytes are a checksum.
        check(TestPdf.build(objects(latin(packed.copyOf().also { it[it.size - 1]++ }), "/Filter /FlateDecode")), "checksum")
        check(TestPdf.build(objects(latin(packed.copyOf(packed.size - 4)), "/Filter /FlateDecode")), "no-checksum")
        check(latin(latin(TestPdf.build(objects(content))).replace("stream\n${content.take(10)}", "stream \n${content.take(10)}")), "space")
        // Pictures inside the page, some with "EI" in what they hold or nothing in front of it.
        fun withPicture(picture: String) = content.lines().let { l -> (l.take(12) + picture + l.drop(12)).joinToString("\n") }
        listOf(
            "q 10 0 0 10 500 300 cm BI /W 8 /H 1 /BPC 1 /IM true /F /AHx ID 81>EI Q", "BI /W 8 /H 1 /BPC 1 /IM true /F [/A85] ID s8W-!~>EI",
            "BI /W 8 /H 2 /BPC 8 /CS /G ID abc\u0001 EI \u0002\u0003\u0004EI Q", "BI /W 1 /H 1 /BPC 8 /CS /G ID \u0081\nEI",
        ).forEachIndexed { i, picture -> check(TestPdf.build(objects(withPicture(picture))), "picture$i") }
        // Numbers as a program has them, and a minus that is a hyphen for the end of a line.
        check(TestPdf.build(objects(content.replace(Regex("(\\S+ \\S+) Td"), "1 0 5.6E-14 1 $1 Tm"))), "exponent")
        check(TestPdf.build(objects(content.replace("(-200.00)", "(\\255200.00)"))), "soft-hyphen")
        // A mark beside an amount.
        val signs = objects(content.replace("(60.00) Tj", "(60.00) Tj ET BT /F2 9 Tf ${"%.2f".format(java.util.Locale.ROOT, 520 - TestPdf.widthOf("60.00", 9.0) - 10)} ${content.substringBefore(" Td (60.00)").substringAfterLast(" ")} Td (4) Tj"))
        check(TestPdf.build(signs.map { it.replace("/F1 3 0 R", "/F1 3 0 R /F2 << /Type /Font /Subtype /Type1 /BaseFont /ZapfDingbats >>") }), "signs")
    }

    /** The last version of an object counts, also when the table of a file is lost. */
    @Test
    fun oldVersions() {
        val old = content.replace("BOOKSHOP", "BOOKSTORE")
        fun pack(number: Int, page: String): String {
            val places = "4 0 "
            return "$number 0 obj\n${TestPdf.stream(latin(deflate(latin("$places<< /Type /Page /Parent 2 0 R /Contents $page >>"))), "/Type /ObjStm /N 1 /First ${places.length} /Filter /FlateDecode")}\nendobj\n"
        }
        val start = objects(content)
        fun file(vararg parts: String) = latin("%PDF-1.5\n" + (0..2).joinToString("") { "${it + 1} 0 obj\n${start[it]}\nendobj\n" } + parts.joinToString("") + "trailer\n<< /Root 1 0 R >>\nstartxref\n3\n%%EOF")
        val contents = "5 0 obj\n${TestPdf.stream(old)}\nendobj\n7 0 obj\n${TestPdf.stream(content)}\nendobj\n"
        check(file(contents, pack(6, "5 0 R"), pack(8, "7 0 R")), "packed-twice")
        check(file(contents, pack(8, "5 0 R"), pack(6, "7 0 R")), "packed-backwards")
        check(file(contents, "4 0 obj\n<< /Type /Page /Parent 2 0 R /Contents 5 0 R >>\nendobj\n", pack(8, "7 0 R")), "loose-first")
        // Taken out in a later version.
        val good = latin(TestPdf.build(start.map { it.replace("/Contents 5 0 R", "/Contents [5 0 R 6 0 R]") } + TestPdf.stream(old)))
        val table = good.length
        check(latin("${good}xref\n6 1\n0000000000 00001 f \ntrailer\n<< /Size 7 /Root 1 0 R /Prev ${good.substringAfter("startxref\n").substringBefore("\n")} >>\nstartxref\n$table\n%%EOF"), "deleted")
    }

    /** Small files that ask for hours of work, or for more memory than a phone has. */
    @Test
    fun hugeRequests() {
        fun font(more: String, vararg streams: String) = objects("BT /F1 9 Tf 40 700 Td (Dec 12) Tj ET", font = "<< /Type /Font /Subtype /TrueType /BaseFont /A $more >>") + streams
        fun table(segments: Int, records: Int): String {
            val bytes = ByteArrayOutputStream()
            fun short(vararg v: Int) = v.forEach { bytes.write(it shr 8); bytes.write(it) }
            short(1, 0, 1, 0, 0, 0)
            bytes.write("cmap".toByteArray()); short(0, 0, 0, 28, 0, 9000)
            short(0, records)
            repeat(records) { short(3, 1, 0, 4 + records * 8) }
            short(4, 0, 0, segments * 2, 0, 0, 0)
            repeat(segments) { short(0xFFFF) }
            short(0)
            repeat(segments) { short(0) }
            repeat(segments * 2) { short(0) }
            return latin(deflate(bytes.toByteArray()))
        }
        val flate = "/Filter /FlateDecode"
        val zeros = latin(deflate(latin("0 ".repeat(8_000_000))))
        val files = listOf(
            TestPdf.build(font("/ToUnicode 6 0 R", TestPdf.stream(latin(deflate(latin("1 beginbfrange <0000> <FFFF> <${"0041".repeat(20_000)}> endbfrange"))), flate))),
            TestPdf.build(font("/ToUnicode 6 0 R", TestPdf.stream(latin(deflate(latin("beginbfrange " + "<0000> <FFFF> <0041> ".repeat(5000) + "endbfrange"))), flate))),
            TestPdf.build(font("/FontDescriptor << /FontFile2 6 0 R >>", TestPdf.stream(table(8000, 1), flate))),
            TestPdf.build(font("/FontDescriptor << /FontFile2 6 0 R >>", TestPdf.stream(table(8000, 40), flate))),
            TestPdf.build(objects(zeros, flate)),
            TestPdf.build(objects(latin(deflate(latin("[" + "0 ".repeat(8_000_000)))), flate)),
            TestPdf.build(objects(zeros, flate).map { it.replace("/Contents 5 0 R", "/Contents [${"5 0 R ".repeat(500)}]") }),
            TestPdf.build(objects(latin(ByteArray(10_000) { -1 }), "/Filter [${"/RL ".repeat(200)}]")),
            latin("%PDF-1.4\n" + (1..20_000).joinToString("") { "$it 0 obj(" }),
            latin("%PDF-1.4\n" + (1..80_000).joinToString("") { "$it 0 obj<<>>stream" }),
            latin("%PDF-1.4\n" + "trailer(".repeat(50_000)),
            latin("%PDF-1.5\n1 0 obj\n${TestPdf.stream(latin(deflate(ByteArray(15_000_000) { 2 })), "/Type /XRef /W [1 0 0] /Size 90000000 /Root 1 0 R $flate")}\nendobj\nstartxref\n9\n%%EOF"),
        )
        files.forEachIndexed { i, bytes ->
            System.getenv("PDF_SAMPLES")?.let { java.io.File(it, "huge$i.pdf").writeBytes(bytes) }
            val start = System.nanoTime()
            assertIs<ImportProblem>(ImportFile.read(bytes), "file $i")
            assertTrue(System.nanoTime() - start < 8_000_000_000, "file $i took ${(System.nanoTime() - start) / 1_000_000} ms")
        }
    }

    /** Whatever is wrong with a file, it is only refused, and quickly. */
    @Test
    fun brokenFilesNeverCrash() {
        val files = listOf(TestPdf.build(objects(content)), TestPdf.build(objects(latin(deflate(latin(content))), "/Filter /FlateDecode")), encrypted(Lock.AES_128))
        val random = Random(7)
        val start = System.nanoTime()
        repeat(1500) { round ->
            val bytes = files[round % files.size].copyOf()
            repeat(1 + random.nextInt(12)) { bytes[8 + random.nextInt(bytes.size - 8)] = random.nextInt(256).toByte() }
            val cut = if (round % 5 == 0) bytes.copyOf(8 + random.nextInt(bytes.size - 8)) else bytes
            ImportFile.read(cut)
        }
        assertTrue(System.nanoTime() - start < 20_000_000_000)
        // Loops: pages that hold themselves, a table that points at itself, a form that draws itself.
        val loop = objects("/X Do", page = "/Resources << /XObject << /X 5 0 R >> >>", more = "/Subtype /Form /Resources << /XObject << /X 5 0 R >> >>")
        ImportFile.read(TestPdf.build(loop))
        ImportFile.read(TestPdf.build(loop.map { it.replace("/Kids [4 0 R]", "/Kids [2 0 R 4 0 R]") }, "/Prev 9"))
        ImportFile.read(latin("%PDF-1.4\n1 0 obj\n" + "[".repeat(100_000)))
        ImportFile.read(latin("%PDF-1.4\n1 0 obj\n" + "<<".repeat(100_000)))
    }

    // Encryption

    private enum class Lock { RC4_40, RC4_128, AES_128, AES_256_OLD, AES_256 }

    private fun md5(data: ByteArray) = MessageDigest.getInstance("MD5").digest(data)

    private fun rc4(key: ByteArray, data: ByteArray) = Cipher.getInstance("RC4").run { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "RC4")); doFinal(data) }

    private fun aes(key: ByteArray, iv: ByteArray, data: ByteArray, padding: String) =
        Cipher.getInstance("AES/CBC/$padding").run { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv)); doFinal(data) }

    private val padding = "28BF4E5E4E758A4164004E56FFFA01082E2E00B6D0683E802F0CA9FE6453697A".chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun hex(data: ByteArray) = data.joinToString("", "<", ">") { "%02X".format(it) }

    /** The hash of PDF 2.0, written from its description and not from the code that is tested. */
    private fun hash2(password: ByteArray, salt: ByteArray): ByteArray {
        var k = MessageDigest.getInstance("SHA-256").digest(password + salt)
        var i = 0
        while (true) {
            var block = ByteArray(0)
            repeat(64) { block += password + k }
            val e = aes(k.copyOf(16), k.copyOfRange(16, 32), block, "NoPadding")
            val rest = java.math.BigInteger(1, e.copyOf(16)).mod(java.math.BigInteger.valueOf(3)).toInt()
            k = MessageDigest.getInstance(arrayOf("SHA-256", "SHA-384", "SHA-512")[rest]).digest(e)
            i++
            if (i >= 64 && (e.last().toInt() and 0xFF) <= i - 32) return k.copyOf(32)
        }
    }

    private fun encrypted(lock: Lock, password: String = ""): ByteArray {
        val id = ByteArray(16) { (it * 7).toByte() }
        val owner = ByteArray(32) { (it * 5 + 1).toByte() }
        val rights = -3904
        val random = Random(3)
        val typed = latin(password)
        val key: ByteArray
        val settings: String
        if (lock < Lock.AES_256_OLD) {
            val size = if (lock == Lock.RC4_40) 5 else 16
            var h = md5((typed + padding).copyOf(32) + owner + ByteArray(4) { (rights shr (8 * it)).toByte() } + id)
            if (size == 16) repeat(50) { h = md5(h.copyOf(size)) }
            key = h.copyOf(size)
            val user = if (size == 5) rc4(key, padding) else {
                var x = rc4(key, md5(padding + id))
                for (i in 1..19) x = rc4(ByteArray(size) { (key[it].toInt() xor i).toByte() }, x)
                x + ByteArray(16)
            }
            settings = when (lock) {
                Lock.RC4_40 -> "/V 1 /R 2"
                Lock.RC4_128 -> "/V 2 /R 3 /Length 128"
                else -> "/V 4 /R 4 /Length 128 /CF << /StdCF << /CFM /AESV2 /AuthEvent /DocOpen /Length 16 >> >> /StmF /StdCF /StrF /StdCF"
            } + " /O ${hex(owner)} /U ${hex(user)}"
        } else {
            key = ByteArray(32) { (it * 11 + 3).toByte() }
            val check = random.nextBytes(8)
            val salt = random.nextBytes(8)
            fun hash(salt: ByteArray) = if (lock == Lock.AES_256) hash2(typed, salt) else MessageDigest.getInstance("SHA-256").digest(typed + salt)
            val sealed = aes(hash(salt), ByteArray(16), key, "NoPadding")
            val rest = random.nextBytes(16)
            settings = "/V 5 /R ${if (lock == Lock.AES_256) 6 else 5} /Length 256 /CF << /StdCF << /CFM /AESV3 /AuthEvent /DocOpen /Length 32 >> >> /StmF /StdCF /StrF /StdCF " +
                "/O ${hex(owner + rest)} /U ${hex(hash(check) + check + salt)} /OE ${hex(owner)} /UE ${hex(sealed)} /Perms ${hex(rest)}"
        }
        val iv = random.nextBytes(16)
        fun own(number: Int, isAes: Boolean) = md5(key + byteArrayOf(number.toByte(), 0, 0, 0, 0) + if (isAes) latin("sAlT") else ByteArray(0)).copyOf(minOf(key.size + 5, 16))
        val data = latin(content)
        val closed = when (lock) {
            Lock.RC4_40, Lock.RC4_128 -> rc4(own(5, false), data)
            Lock.AES_128 -> iv + aes(own(5, true), iv, data, "PKCS5Padding")
            else -> iv + aes(key, iv, data, "PKCS5Padding")
        }
        return TestPdf.build(objects(latin(closed)) + "<< /Filter /Standard $settings /P $rights >>", "/Encrypt 6 0 R /ID [${hex(id)} ${hex(id)}]")
    }

    /** Many banks lock their files against changes. Those open without a password. */
    @Test
    fun lockedAgainstChanges() = Lock.entries.forEach { check(encrypted(it), it.name.lowercase()) }

    @Test
    fun lockedWithAPassword() = Lock.entries.forEach { assertEquals(ImportProblem.LOCKED, ImportFile.read(encrypted(it, "secret")), it.name) }

    // Letters

    private fun font(settings: String) = TestPdf.build(objects(content, font = "<< /Type /Font $settings >>"))

    private val names = (32..255).associateWith { PdfLetters.WINDOWS[it] }.filterValues { it != null }

    @Test
    fun fontsWithTheirOwnCodes() {
        // Every letter one place further, which only the file itself explains.
        val moved = content.replace(Regex("\\((.*)\\) Tj")) { m ->
            val text = m.groupValues[1].replace("\\(", "(").replace("\\)", ")")
            "<" + text.map { "%02X".format(if (it == ' ') 32 else it.code + 1) }.joinToString("") + "> Tj"
        }
        val widths = "/FirstChar 33 /LastChar 255 /Widths [${(33..255).joinToString(" ") { (Pdf.widthOfCode(it - 1, false) * 1000).toInt().toString() }}]"
        fun file(font: String, vararg more: String) = TestPdf.build(objects(moved, font = "<< /Type /Font /Subtype /Type1 /BaseFont /ABCDEF+Some $widths $font >>") + more)
        val map = "1 begincodespacerange <00> <FF> endcodespacerange 2 beginbfrange <21> <7F> <0020> <A1> <FF> <00A0> endbfrange"
        check(file("/ToUnicode 6 0 R", TestPdf.stream(map)), "tounicode")
        val glyphs = ('A'..'Z').joinToString(" ") { "/$it" }
        val small = ('a'..'z').joinToString(" ") { "/$it" }
        check(file("/Encoding << /Differences [41 /parenleft /parenright 45 /comma /hyphen /period 49 /zero /one /two /three /four /five /six /seven /eight /nine 66 $glyphs 98 $small 202 /Eacute] >>"), "differences")
        // Without any explanation nothing is made up.
        val unknown = file("/ToUnicode 6 0 R", TestPdf.stream("1 beginbfrange <42> <7F> <0041> endbfrange"))
        assertEquals(ImportProblem.PDF, ImportFile.read(unknown))
    }

    /** Glyphs called "0" and "2e", with the usual names for the letters. */
    @Test
    fun namesThatAreCodes() {
        val digits = ('0'..'9').joinToString(" ") { "/$it" }
        val font = "/Subtype /Type1 /BaseFont /ABCDEF+Some /FirstChar 32 /LastChar 255 /Widths [${(32..255).joinToString(" ") { (Pdf.widthOfCode(it, false) * 1000).toInt().toString() }}] " +
            "/Encoding << /Differences [40 /parenleft /parenright 44 /2c /2d /2e 48 $digits 65 ${('A'..'Z').joinToString(" ") { "/$it" }} 97 ${('a'..'z').joinToString(" ") { "/$it" }} 201 /Eacute] >>"
        check(font(font), "names")
    }

    /** Letters numbered as on a mainframe, in a font that is drawn at size 1. */
    @Test
    fun mainframeLetters() {
        val codes = PdfLetters.MAINFRAME.entries.associate { it.value to it.key }
        val drawn = content.replace(Regex("/F1 ([\\d.]+) Tf ([\\d.]+) ([\\d.]+) Td \\((.*)\\) Tj")) { m ->
            val (_, x, y, text) = m.destructured
            "/F1 1 Tf $x $y Td <" + text.replace("\\(", "(").replace("\\)", ")").map { "%02X".format(codes.getValue(it.toString())) }.joinToString("") + "> Tj"
        }
        val widths = (0x40..0xFF).joinToString(" ") { code -> PdfLetters.MAINFRAME[code]?.let { "%.3f".format(java.util.Locale.ROOT, Pdf.widthOfCode(latin(it)[0].toInt() and 0xFF, false) * 9) } ?: "0" }
        val font = "<< /Type /Font /Subtype /Type3 /FontBBox [0 -2 9 7] /FontMatrix [1 0 0 1 0 0] /FirstChar 64 /LastChar 255 /Widths [$widths] /CharProcs << >> " +
            "/Encoding << /Differences [64 ${(0x40..0xFF).filter { it in PdfLetters.MAINFRAME }.joinToString(" ") { "$it /G${it}x" }}] >> >>"
        val file = TestPdf.build(objects(drawn, font = font))
        assertEquals("60.00 CAFÉ (ÉRABLE), 200.00 PAYMENT THANK YOU, 15.00 BOOKSHOP", assertIs<ImportReady>(ImportFile.read(file)).file.rows().joinToString { "${it.cents / 100}.00 ${it.description}" })
    }

    /** Looking for the end of a picture that has none, over and over, would take minutes. */
    @Test
    fun picturesWithoutAnEnd() {
        val file = TestPdf.build(objects("ID ".repeat(100_000)))
        val time = kotlin.time.measureTime { assertIs<ImportProblem>(ImportFile.read(file)) }
        assertTrue(time.inWholeMilliseconds < 1000, "$time")
    }

    // Pages

    @Test
    fun pagesOnTheirSide() {
        check(TestPdf.build(objects("0 1 -1 0 792 0 cm\n$content", page = "/MediaBox [0 0 792 612]")), "sideways")
        check(TestPdf.build(objects("0 1 -1 0 792 0 cm\n$content", page = "/MediaBox [0 0 792 612] /Rotate 90")), "rotated")
        // Text along the edge of the page does not belong to the lines.
        check(TestPdf.build(objects("$content\nBT /F1 9 Tf 0 1 -1 0 20 100 Tm (Form 1234 12.00 in the margin) Tj ET")), "margin")
    }

    @Test
    fun hiddenText() {
        check(TestPdf.build(objects("$content\nBT /F1 9 Tf 3 Tr 40 300 Td (Dec 15 Dec 15 HIDDEN 99.00) Tj ET")), "hidden")
        // All of it hidden, over a picture: what a scanner has read.
        check(TestPdf.build(objects("3 Tr\n$content")), "scanned")
        assertEquals(ImportProblem.PICTURE, ImportFile.read(TestPdf.build(objects("0 0 612 792 re f"))))
        assertNotEquals(ImportProblem.PICTURE, ImportFile.read(latin("%PDF-1.7")))
    }

    /** Text can be spread over forms, get its font in another way, and be placed letter by letter. */
    @Test
    fun otherWaysToWrite() {
        val form = TestPdf.stream(content, "/Type /XObject /Subtype /Form /Matrix [1 0 0 1 0 5]")
        check(TestPdf.build(objects("q /X Do Q", page = "/Resources << /Font << /F1 3 0 R >> /XObject << /X 6 0 R >> >>") + form), "form")
        val byState = content.replace(Regex("/F1 [\\d.]+ Tf"), "/G gs")
        check(TestPdf.build(objects(byState, page = "/Resources << /ExtGState << /G << /Font [3 0 R 9] >> >> >>")), "state")
        val apart = content.replace(Regex("\\(([^\\\\\n]*)\\) Tj")) { m -> "[" + m.groupValues[1].map { "($it) -20" }.joinToString(" ") + "] TJ" }
        check(TestPdf.build(objects(apart)), "letters")
        val twice = content + content.replace(Regex("Tf ([\\d.]+)")) { "Tf ${"%.2f".format(java.util.Locale.ROOT, it.groupValues[1].toDouble() + 0.2)}" }
        check(TestPdf.build(objects(twice)), "bold")
    }
}
