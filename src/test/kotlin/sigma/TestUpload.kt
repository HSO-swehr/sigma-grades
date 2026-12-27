package sigma

import sigma.domain.PruefungsblockId
import java.net.http.HttpResponse

/** The empty template for a file with Bewertungen (user story U8). */
const val VORLAGE = "/assets/bewertungen-vorlage.xlsx"

/** The address of the upload of the Bewertungen of a Pruefungsblock (user story U8). */
fun uploadUrl(id: PruefungsblockId) = "/pruefungsblock/$id/hochladen"

/** The buttons of the page for the upload and of its preview (user story U9). */
val PRUEFEN = "aktion" to "pruefen"
val SPEICHERN = "aktion" to "speichern"

/** The checkboxes of the preview, as a browser sends them. */
val NAMEN_BESTAETIGT = "namenBestaetigt" to "ja"
val WEGFALL_BESTAETIGT = "wegfallBestaetigt" to "ja"

/** Sends the form for the upload. The [file] is a [ByteArray] or a [FormFile]. */
fun TestClient.uploadBewertungen(
    id: PruefungsblockId,
    file: Any,
): HttpResponse<String> = postMultipart(uploadUrl(id), csrf("/"), PRUEFEN, "datei" to file)

/** Sends the form of a preview with this field `vorschau` and the ticked [confirmations]. */
fun TestClient.saveBewertungen(
    id: PruefungsblockId,
    vorschau: String,
    vararg confirmations: Pair<String, String>,
): HttpResponse<String> =
    postMultipart(uploadUrl(id), csrf("/"), SPEICHERN, "vorschau" to vorschau, *confirmations)

/** Sends the form of the [preview] as it is. */
fun TestClient.saveBewertungen(
    id: PruefungsblockId,
    preview: HttpResponse<String>,
    vararg confirmations: Pair<String, String>,
): HttpResponse<String> = saveBewertungen(id, vorschau(preview), *confirmations)

/** The hidden field of the preview, as a browser sends it. */
fun vorschau(preview: HttpResponse<String>): String {
    val fields = Regex("name=\"vorschau\" value=\"([^\"]*)\"").findAll(preview.body()).toList()
    return unescapeHtml(fields.single().groupValues[1])
}
