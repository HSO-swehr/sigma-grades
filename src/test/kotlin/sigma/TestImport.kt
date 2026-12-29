package sigma

import java.net.http.HttpResponse

/** The address of the import of a list of Pruefungsbloecke (user story U20). */
const val IMPORT = "/pruefungsbloecke/importieren"

/** Sends the form for the upload. The [file] is a [ByteArray] or a [FormFile]. */
fun TestClient.uploadList(file: Any): HttpResponse<String> =
    postMultipart(IMPORT, csrf("/"), "aktion" to "pruefen", "datei" to file)

/** Sends the form of the preview with this field `zeilen`. */
fun TestClient.confirmImport(zeilen: String): HttpResponse<String> =
    postMultipart(IMPORT, csrf("/"), "aktion" to "importieren", "zeilen" to zeilen)

/** Sends the form of the [preview] as it is. */
fun TestClient.confirmImport(preview: HttpResponse<String>): HttpResponse<String> =
    confirmImport(zeilen(preview))

/** The hidden field of the preview, as a browser sends it. */
fun zeilen(preview: HttpResponse<String>): String {
    val fields = Regex("name=\"zeilen\" value=\"([^\"]*)\"").findAll(preview.body()).toList()
    return unescapeHtml(fields.single().groupValues[1])
}

/** The text that a browser makes of the escaped [html]. Fails for an entity it does not know. */
fun unescapeHtml(html: String): String {
    val entities = mapOf("#34" to "\"", "#39" to "'", "lt" to "<", "gt" to ">", "amp" to "&")
    return Regex("&([^;&]*);").replace(html) { entities.getValue(it.groupValues[1]) }
}

/**
 * The rows of all tables of a page: the cells separated by "|", the entries of a list inside a
 * cell by ";".
 */
fun tableRows(html: String): List<String> =
    Regex("<tr>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL)
        .findAll(html)
        .map { row ->
            Regex("<t[hd][^>]*>(.*?)</t[hd]>", RegexOption.DOT_MATCHES_ALL)
                .findAll(row.groupValues[1])
                .joinToString("|") { cell ->
                    val entries =
                        Regex("<li>(.*?)</li>", RegexOption.DOT_MATCHES_ALL)
                            .findAll(cell.groupValues[1])
                            .toList()
                    if (entries.isEmpty()) {
                        unescapeHtml(cell.groupValues[1].trim())
                    } else {
                        entries.joinToString(";") { unescapeHtml(it.groupValues[1].trim()) }
                    }
                }
        }.toList()

/** The columns of the preview. */
val PREVIEW_HEADERS =
    listOf(
        "Zeile",
        "Datum",
        "Beginn",
        "Namen",
        "Prüfer*innen",
        "Art",
        "Studiengänge",
        "Status",
    )

/**
 * The rows of the preview with all of their text: first the cells before the status, then every
 * text in the cell of the status. An entry of a list begins with "- ", so that a test tells it from
 * a heading like "Bisher:" and one name with a separator in it from two names.
 */
fun previewRows(html: String): List<List<String>> =
    Regex("<tr>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL)
        .findAll(html)
        .map { row ->
            Regex("<t[hd][^>]*>(.*?)</t[hd]>", RegexOption.DOT_MATCHES_ALL)
                .findAll(row.groupValues[1])
                .flatMap { texts(it.groupValues[1]) }
                .toList()
        }.toList()

/** The texts between the tags of a [cell]. An empty cell has one empty text. */
private fun texts(cell: String): List<String> =
    cell
        // Only says where a line may break.
        .replace("<wbr>", "")
        .replace("<li>", "\n- ")
        .replace(Regex("<[^>]+>"), "\n")
        .lines()
        .map { unescapeHtml(it.trim()) }
        .filter { it.isNotEmpty() }
        .ifEmpty { listOf("") }
