package sigma

/** Two blocks of digits with the same hash code. */
val COLLIDING_DIGITS = listOf("71000710", "00721006")

/** Three blocks with the same hash code that a Benutzerkennung can contain. */
val COLLIDING_LETTERS = listOf("az", "b[", "c<")

/**
 * Different texts of the same length and with the same hash code, as somebody can prepare them to
 * slow down a set or a map. Every text consists of [length] of the [blocks].
 */
fun collidingTexts(
    count: Int,
    blocks: List<String>,
    length: Int,
): List<String> {
    val texts =
        List(count) { index ->
            generateSequence(index) { it / blocks.size }
                .take(length)
                .joinToString("") { blocks[it % blocks.size] }
        }
    check(texts.toSet().size == count) { "$length blocks are too few for $count texts" }
    check(texts.all { it.hashCode() == texts.first().hashCode() }) { "The hash codes differ" }
    return texts
}
