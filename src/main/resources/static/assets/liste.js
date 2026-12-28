// Completes htmx for a list that changes with every choice above it: the Pruefungsbloecke and the
// students that a search finds. Without JavaScript the same form shows the same list, so everything
// unexpected is left to the browser.
(() => {
    const form = document.getElementById("auswahl");
    const reset = document.getElementById("auswahl-zuruecksetzen");
    const spoken = document.getElementById("ergebnis-ansage");
    const list = new URL(form.action);
    let isReset = false;
    let hadFocus = false;

    const result = () => document.getElementById("ergebnis");
    const hasFocus = () => result().contains(document.activeElement);

    // The result is replaced as a whole, so a screen reader would not read it. After a search for
    // Studiengaenge the page marks what it says about the hits. Otherwise the list is the result.
    function read() {
        const hits = form.querySelector("[data-vorlesen]");
        spoken.textContent = (hits ?? result().querySelector("caption, p")).textContent.trim();
    }

    // Somebody can already be in the list when it changes. htmx gives the focus back to the element
    // with the same ID. If there is none any more, the focus must not get lost either.
    function keepFocus() {
        if (hadFocus && !hasFocus()) result().focus();
    }

    // htmx remembers the last button and would send its name with every later change, too.
    form.addEventListener("htmx:configRequest", (event) => {
        const { parameters, triggeringEvent } = event.detail;
        if (triggeringEvent?.type !== "submit") delete parameters.aktion;
    });

    form.addEventListener("htmx:beforeRequest", (event) => {
        if (isReset) event.preventDefault();
    });

    document.body.addEventListener("htmx:beforeSwap", (event) => {
        const { xhr } = event.detail;
        const isList = new URL(xhr.responseURL).pathname === list.pathname;
        if (isList && xhr.status === 200) {
            hadFocus = hasFocus();
            return;
        }
        event.preventDefault();
        // The login page says why the Sitzung has ended, but only once. An error appears again.
        if (isList) form.submit();
        else location.assign(xhr.responseURL);
    });

    document.body.addEventListener("htmx:afterSwap", () => {
        // An address with a Semester does not lead to the new selection.
        if (location.search) history.replaceState(null, "", list);
        keepFocus();
        read();
    });

    // Otherwise an old list would stay below the new fields.
    document.body.addEventListener("htmx:sendError", () => {
        const text = document.createElement("p");
        // The button Anzeigen sends the form, the search for Studiengaenge sends the same fields.
        const sender = document.getElementById("anzeigen") ?? form.querySelector("button");
        const button = sender.textContent;
        text.textContent =
            `Die Liste konnte nicht geladen werden. Bitte versuchen Sie es mit „${button}“ noch ` +
            "einmal.";
        hadFocus = hasFocus();
        result().replaceChildren(text);
        keepFocus();
        spoken.textContent = text.textContent;
    });

    // What was typed just before must not become the selection again.
    reset.addEventListener("submit", () => {
        isReset = true;
        htmx.trigger(form, "htmx:abort");
    });
    // The browser can show this page again as it was left.
    window.addEventListener("pageshow", () => {
        isReset = false;
    });
})();
