package app.expenser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.expenser.resources.Res
import app.expenser.resources.about_section
import app.expenser.resources.ask_title
import app.expenser.resources.data_encrypted
import app.expenser.resources.data_not_encrypted
import app.expenser.resources.licence_public_domain
import app.expenser.resources.licence_read
import app.expenser.resources.licences
import app.expenser.resources.privacy
import app.expenser.resources.privacy_ask
import app.expenser.resources.privacy_copies
import app.expenser.resources.privacy_copies_title
import app.expenser.resources.privacy_data
import app.expenser.resources.privacy_data_title
import app.expenser.resources.privacy_hint
import app.expenser.resources.privacy_internet
import app.expenser.resources.privacy_internet_title
import app.expenser.resources.privacy_photos
import app.expenser.resources.privacy_photos_title
import app.expenser.resources.source_code
import app.expenser.resources.version
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private const val SOURCE = "github.com/nthinsrs/expenser"

/** The last card in Settings. */
@Composable
fun AboutSection(appVersion: String, onPrivacy: () -> Unit, onLicences: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    SectionCard {
        SectionTitle(stringResource(Res.string.about_section), stringResource(Res.string.version, appVersion))
        NavRow(
            stringResource(Res.string.privacy),
            subtitle = stringResource(Res.string.privacy_hint),
            leading = { SettingIcon(Icons.Rounded.PrivacyTip) },
            onClick = onPrivacy,
        )
        Divider()
        NavRow(
            stringResource(Res.string.source_code),
            subtitle = SOURCE,
            leading = { SettingIcon(Icons.Rounded.Code) },
        ) { runCatching { uriHandler.openUri("https://$SOURCE") } }
        Divider()
        NavRow(
            stringResource(Res.string.licences),
            leading = { SettingIcon(Icons.Rounded.Description) },
            onClick = onLicences,
        )
    }
}

/** [encrypted] is null when it is not known. */
@Composable
fun PrivacyScreen(encrypted: Boolean?, onBack: () -> Unit) {
    val database = when (encrypted) {
        true -> Res.string.data_encrypted
        false -> Res.string.data_not_encrypted
        null -> null
    }
    val parts: List<Pair<StringResource, List<StringResource>>> = listOf(
        Res.string.privacy_data_title to listOfNotNull(Res.string.privacy_data, database),
        Res.string.privacy_internet_title to listOf(Res.string.privacy_internet),
        Res.string.privacy_copies_title to listOf(Res.string.privacy_copies),
        Res.string.ask_title to listOf(Res.string.privacy_ask),
        Res.string.privacy_photos_title to listOf(Res.string.privacy_photos),
    )
    ListScreen(stringResource(Res.string.privacy), onBack) {
        parts.forEach { (title, texts) ->
            item(title.key) {
                SectionCard {
                    SectionTitle(stringResource(title), maxLines = 2)
                    Paragraphs(texts.map { stringResource(it) })
                }
            }
        }
    }
}

/** What is in the app and who made it, by licence. Everything that ends up in the APK belongs here. */
enum class Licence(val title: String, internal val file: String, val software: List<Pair<String, String>>) {
    APACHE(
        "Apache License 2.0", "Apache-2.0.txt",
        listOf(
            "Expenser" to "The Expenser authors",
            "Android and Jetpack" to "The Android Open Source Project",
            "Compose Multiplatform" to "JetBrains",
            "Kotlin" to "JetBrains",
            "Material Icons" to "Google",
            "SQLDelight" to "Square",
        ),
    ),
    SQLCIPHER("BSD 3-Clause License", "SQLCipher.txt", listOf("SQLCipher" to "Zetetic")),
}

@Composable
fun LicencesScreen(onBack: () -> Unit, onOpen: (Licence) -> Unit) {
    ListScreen(stringResource(Res.string.licences), onBack) {
        Licence.entries.forEach { licence ->
            item(licence.name) {
                SectionCard {
                    SectionTitle(licence.title, action = stringResource(Res.string.licence_read), maxLines = 2) { onOpen(licence) }
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        licence.software.forEach { (name, owner) ->
                            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                                Text(name, style = MaterialTheme.typography.titleMedium)
                                Note(owner)
                            }
                        }
                    }
                    if (licence == Licence.SQLCIPHER) {
                        Spacer(Modifier.height(12.dp))
                        Note(stringResource(Res.string.licence_public_domain))
                    }
                }
            }
        }
    }
}

@Composable
fun LicenceScreen(licence: Licence, onBack: () -> Unit) {
    val read = rememberLicenceReader()
    val text by computed(licence) { paragraphs(read(licence.file)) }
    ListScreen(licence.title, onBack) {
        text?.let { item("text") { SectionCard { Paragraphs(it) } } }
    }
}

@Composable
private fun Paragraphs(texts: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        texts.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}

/** The files have lines of 80 letters. On a phone these have to flow. A new paragraph starts after an empty line and at a point of a list. */
internal fun paragraphs(text: String): List<String> {
    val result = ArrayList<StringBuilder>()
    var isNew = true
    text.lineSequence().map { it.trim() }.forEach { line ->
        if (line.isEmpty()) {
            isNew = true
        } else {
            if (isNew || line.startsWith("* ")) result += StringBuilder(line) else result.last().append(' ').append(line)
            isNew = false
        }
    }
    return result.map { it.toString() }
}
