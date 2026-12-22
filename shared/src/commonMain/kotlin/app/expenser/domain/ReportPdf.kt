package app.expenser.domain

/** The words and formats of a report, already in the user's language. */
class ReportStrings(
    val title: String,
    val subtitle: String,
    val income: String,
    val spent: String,
    val left: String,
    val byCategory: String,
    val byMonth: String,
    val entries: String,
    val receipts: String,
    val budget: String,
    val date: String,
    val category: String,
    val description: String,
    val amount: String,
    val page: (page: Int, count: Int) -> String,
    val month: (MonthKey) -> String,
    val money: (Long) -> String,
    val percent: (Int) -> String,
    val nameOf: (Category) -> String,
)

/** A receipt photo of [entry], with its proportions. [load] is called when it is written. */
class ReportPhoto(val entry: Entry, val width: Int, val height: Int, val load: () -> Jpeg)

/** Lays a [Report] out on US Letter pages, the usual paper size in Canada. */
class ReportPdf private constructor(
    private val report: Report,
    categories: List<Category>,
    private val s: ReportStrings,
) {
    private val byId = categories.associateBy { it.id }
    private val pdf = Pdf()
    private val left = 48.0
    private val right = pdf.width - 48.0
    private val bottom = pdf.height - 60.0
    private var y = 0.0

    private fun newPage() {
        pdf.addPage()
        y = 56.0
    }

    /** Starts a new page when [height] does not fit any more. Returns true if it did. */
    private fun need(height: Double): Boolean {
        if (y + height <= bottom) return false
        newPage()
        return true
    }

    private fun build(listEntries: Boolean, photos: List<ReportPhoto>): Pdf {
        newPage()
        header()
        totals()
        if (report.months.isNotEmpty()) months()
        categories(s.byCategory, report.summary.expenseRows, report.summary.spentCents)
        categories(s.income, report.summary.incomeRows, report.summary.incomeCents)
        if (listEntries && report.entries.isNotEmpty()) entries()
        if (photos.isNotEmpty()) photos(photos)
        val count = pdf.pageCount
        repeat(count) { i ->
            pdf.onPage(i) {
                text("Expenser", left, height - 32.0, 8.0, color = GREY)
                text(s.page(i + 1, count), right, height - 32.0, 8.0, color = GREY, align = Pdf.Align.RIGHT)
            }
        }
        return pdf
    }

    /** Four to a page, which leaves the small print readable. */
    private fun photos(photos: List<ReportPhoto>) {
        val gap = 20.0
        val w = (right - left - gap) / 2
        photos.chunked(4).forEachIndexed { sheet, four ->
            newPage()
            if (sheet == 0) section(s.receipts)
            val top = y
            val cell = (bottom - top - gap) / 2
            val h = cell - 30
            four.forEachIndexed { i, photo ->
                val x = left + (i % 2) * (w + gap)
                val at = top + (i / 2) * (cell + gap)
                val e = photo.entry
                val name = e.description.ifBlank { byId[e.categoryId]?.let(s.nameOf) ?: "?" }
                val amount = s.money(e.amountCents)
                pdf.text(Pdf.ellipsize(name, w - Pdf.textWidth(amount, 9.0, bold = true) - 10, 9.0, bold = true), x, at, 9.0, bold = true)
                pdf.text(amount, x + w, at, 9.0, bold = true, align = Pdf.Align.RIGHT)
                pdf.text(e.date.toString(), x, at + 12, 8.5, color = GREY)
                val scale = minOf(w / photo.width, h / photo.height)
                pdf.image(x, at + 20, photo.width * scale, photo.height * scale, photo.load)
            }
        }
    }

    private fun header() {
        pdf.text(Pdf.ellipsize(s.title, right - left, 22.0, bold = true), left, y + 14, 22.0, bold = true)
        y += 32
        pdf.text(s.subtitle, left, y, 9.0, color = GREY)
        y += 26
    }

    private fun totals() {
        val cells = when (val h = report.summary.headline) {
            is Headline.SpentOnly -> listOf(s.spent to h.spentCents)
            is Headline.WithIncome -> listOf(s.income to h.incomeCents, s.spent to h.spentCents, s.left to h.leftCents)
        }
        val gap = 12.0
        val w = (right - left - gap * 2) / 3
        cells.forEachIndexed { i, (label, cents) ->
            val x = left + i * (w + gap)
            pdf.rect(x, y, w, 46.0, PANEL)
            pdf.text(label, x + 12, y + 17, 9.0, color = GREY)
            pdf.text(s.money(cents), x + 12, y + 36, 15.0, bold = true)
        }
        y += 46 + 28
    }

    private fun section(title: String) {
        // Keep a title together with the first rows under it.
        need(70.0)
        pdf.text(title, left, y, 13.0, bold = true)
        y += 10
        pdf.line(left, y, right, y, RULE)
        y += 16
    }

    private fun months() {
        val withIncome = report.months.any { it.incomeCents > 0 }
        val most = report.months.maxOf { it.spentCents }
        val barLeft = left + 110
        val barWidth = (if (withIncome) 190.0 else 290.0)
        section(s.byMonth)
        if (withIncome) {
            pdf.text(s.spent, right - 90, y, 8.5, color = GREY, align = Pdf.Align.RIGHT)
            pdf.text(s.income, right, y, 8.5, color = GREY, align = Pdf.Align.RIGHT)
            y += 15
        }
        report.months.forEach { m ->
            need(16.0)
            pdf.text(s.month(m.month), left, y, 9.5)
            if (m.spentCents > 0) pdf.rect(barLeft, y - 7.5, maxOf(barWidth * m.spentCents / most, 1.0), 8.0, ACCENT)
            pdf.text(s.money(m.spentCents), if (withIncome) right - 90 else right, y, 9.5, align = Pdf.Align.RIGHT)
            if (withIncome) pdf.text(s.money(m.incomeCents), right, y, 9.5, align = Pdf.Align.RIGHT)
            y += 16
        }
        y += 20
    }

    private fun categories(title: String, rows: List<CategoryTotal>, total: Long) {
        val shown = rows.filter { it.totalCents > 0 }
        if (shown.isEmpty()) return
        section(title)
        val withBudget = shown.any { it.budget != null }
        if (withBudget) {
            pdf.text(s.budget, right - 160, y, 8.5, color = GREY, align = Pdf.Align.RIGHT)
            y += 15
        }
        shown.forEach { row ->
            need(17.0)
            pdf.rect(left, y - 7.5, 8.0, 8.0, row.category.colour and 0xFFFFFF)
            pdf.text(Pdf.ellipsize(s.nameOf(row.category), 220.0, 10.0), left + 16, y, 10.0)
            row.budget?.let { pdf.text(s.money(it.budgetCents), right - 160, y, 10.0, color = GREY, align = Pdf.Align.RIGHT) }
            pdf.text(s.percent(row.percentOfMonth), right - 90, y, 10.0, color = GREY, align = Pdf.Align.RIGHT)
            pdf.text(s.money(row.totalCents), right, y, 10.0, align = Pdf.Align.RIGHT)
            y += 17
        }
        pdf.line(left, y - 9, right, y - 9, RULE)
        y += 5
        pdf.text(s.money(total), right, y, 10.0, bold = true, align = Pdf.Align.RIGHT)
        y += 32
    }

    private fun entries() {
        section(s.entries)
        entriesHeader()
        report.entries.forEach { e ->
            if (need(14.0)) entriesHeader()
            val category = byId[e.categoryId]
            pdf.text(e.date.toString(), left, y, 9.0)
            pdf.text(Pdf.ellipsize(category?.let(s.nameOf) ?: "?", 120.0, 9.0), left + 64, y, 9.0)
            pdf.text(Pdf.ellipsize(e.description, 220.0, 9.0), left + 194, y, 9.0)
            pdf.text((if (e.kind == Kind.INCOME) "+" else "") + s.money(e.amountCents), right, y, 9.0, align = Pdf.Align.RIGHT)
            y += 14
        }
    }

    private fun entriesHeader() {
        pdf.text(s.date, left, y, 8.5, color = GREY)
        pdf.text(s.category, left + 64, y, 8.5, color = GREY)
        pdf.text(s.description, left + 194, y, 8.5, color = GREY)
        pdf.text(s.amount, right, y, 8.5, color = GREY, align = Pdf.Align.RIGHT)
        y += 15
    }

    companion object {
        private const val GREY = 0x5F6068L
        private const val RULE = 0xD0D0D8L
        private const val PANEL = 0xF1F1F8L
        private const val ACCENT = 0x3550DCL

        fun write(
            report: Report,
            categories: List<Category>,
            strings: ReportStrings,
            listEntries: Boolean,
            photos: List<ReportPhoto> = emptyList(),
            sink: (ByteArray) -> Unit,
        ) = ReportPdf(report, categories, strings).build(listEntries, photos).write(strings.title, sink)
    }
}
