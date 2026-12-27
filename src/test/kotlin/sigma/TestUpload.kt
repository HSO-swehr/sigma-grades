package sigma

import sigma.domain.PruefungsblockId
import java.net.http.HttpResponse

/** The empty template for a file with Bewertungen (user story U8). */
const val VORLAGE = "/assets/bewertungen-vorlage.xlsx"

/** The address of the upload of the Bewertungen of a Pruefungsblock (user story U8). */
fun uploadUrl(id: PruefungsblockId) = "/pruefungsblock/$id/hochladen"

/** Sends the form for the upload. The [file] is a [ByteArray] or a [FormFile]. */
fun TestClient.uploadBewertungen(
    id: PruefungsblockId,
    file: Any,
): HttpResponse<String> = postMultipart(uploadUrl(id), csrf("/"), "datei" to file)
