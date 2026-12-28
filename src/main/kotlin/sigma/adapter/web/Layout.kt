package sigma.adapter.web

/** A page that can be opened from every other page. */
data class NavigationEntry(
    val text: String,
    val url: String,
)

/** The colour of a message. The [cssClass] is defined in `sigma.css`. */
enum class MessageKind(
    val cssClass: String,
) {
    /** The action was not carried out. */
    ERROR("fehler"),

    /** Something to note. */
    WARNING("warnung"),

    /** The action was carried out. */
    SUCCESS("erfolg"),
}

data class Message(
    val text: String,
    val kind: MessageKind,
)

/** The look of a link that leads to an action. The [cssClass] is defined in `sigma.css`. */
enum class ActionKind(
    val cssClass: String,
) {
    /** What usually comes next. A page has at most one such link. */
    NEXT_STEP("gefuellt"),
    NORMAL("umriss"),

    /** Deletes or removes something. */
    DELETING("umriss rot"),
}

/** A link to an action. It looks like a button. */
data class ActionLink(
    val text: String,
    val url: String,
    val kind: ActionKind = ActionKind.NORMAL,
)

/** The link at the top of a page to the page above it. */
data class BackLink(
    val text: String,
    val url: String,
)
