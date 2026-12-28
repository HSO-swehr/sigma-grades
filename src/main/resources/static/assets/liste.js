// Completes htmx for the list that changes with every choice above it. Without JavaScript the same
// form shows the same list, so everything unexpected is left to the browser.
(() => {
    const form = document.getElementById("auswahl");
    const reset = document.getElementById("auswahl-zuruecksetzen");
    const spoken = document.getElementById("ergebnis-ansage");
    const list = new URL(form.action);
    let isReset = false;

    // The result is replaced as a whole, so a screen reader would not read it.
    function read() {
        spoken.textContent = document.querySelector("#ergebnis :is(caption, p)").textContent;
    }

    form.addEventListener("htmx:beforeRequest", (event) => {
        if (isReset) event.preventDefault();
    });

    document.body.addEventListener("htmx:beforeSwap", (event) => {
        const { xhr } = event.detail;
        const isList = new URL(xhr.responseURL).pathname === list.pathname;
        if (isList && xhr.status === 200) return;
        event.preventDefault();
        // The login page says why the Sitzung has ended, but only once. An error appears again.
        if (isList) form.submit();
        else location.assign(xhr.responseURL);
    });

    document.body.addEventListener("htmx:afterSwap", () => {
        // An address with a Semester does not lead to the new selection.
        if (location.search) history.replaceState(null, "", list);
        read();
    });

    // Otherwise an old list would stay below the new fields.
    document.body.addEventListener("htmx:sendError", () => {
        const text = document.createElement("p");
        text.textContent =
            "Die Liste konnte nicht geladen werden. Bitte versuchen Sie es mit „Anzeigen“ noch " +
            "einmal.";
        document.getElementById("ergebnis").replaceChildren(text);
        read();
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
