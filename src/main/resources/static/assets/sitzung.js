// Shows a hint before the Sitzung ends and changes to the login afterwards. The server decides
// about the time and the text, so that all tabs show the same. Asking does not extend the Sitzung.
(() => {
    const hint = document.getElementById("sitzung-hinweis");
    const form = document.getElementById("sitzung-verlaengern");
    if (!hint || !form) return;
    const section = document.getElementById("sitzung");
    const sitzungId = section.dataset.id;

    const MAX_SECONDS = 60; // Activity in another tab changes the end.
    let timer;
    let focusedBefore = null;

    // Returns null and leaves the page if its Sitzung has ended: either the server redirects to the
    // login page, or somebody has logged in again in another tab.
    async function request(url, options) {
        const response = await fetch(url, options);
        if (response.redirected) {
            location.replace(response.url);
            return null;
        }
        if (!response.ok) throw new Error(`Status ${response.status}`);
        const status = await response.json();
        if (status.id !== sitzungId) {
            location.replace("/");
            return null;
        }
        return status;
    }

    function askAgainIn(seconds) {
        clearTimeout(timer);
        timer = setTimeout(check, Math.min(seconds, MAX_SECONDS) * 1000);
    }

    function show(status) {
        // Screen readers would read the same text again.
        if (hint.textContent !== status.hint) hint.textContent = status.hint;
        form.hidden = !status.canExtend;
        askAgainIn(status.secondsUntilNextChange);
    }

    async function check() {
        try {
            const status = await request("/sitzung");
            if (status) show(status);
        } catch {
            askAgainIn(MAX_SECONDS);
        }
    }

    // Scrolls only if the hint has just covered what has the focus of the keyboard.
    function uncoverFocus() {
        const focused = document.querySelector("main :focus-visible");
        if (!focused || !section.offsetHeight) return;
        const covering = section.getBoundingClientRect();
        const { top, bottom } = focused.getBoundingClientRect();
        if (top < covering.bottom && bottom > covering.top) {
            focused.scrollIntoView({ block: "nearest" });
        }
    }

    async function extend(event) {
        event.preventDefault();
        const hadFocus = form.contains(document.activeElement);
        try {
            const body = new URLSearchParams(new FormData(form));
            const status = await request(form.action, { method: "POST", body });
            if (!status) return;
            show(status);
            if (!status.hint) hint.textContent = "Ihre Sitzung wurde verlängert.";
            // The button has disappeared, so the focus returns to where it was.
            if (hadFocus) (focusedBefore?.isConnected ? focusedBefore : hint).focus();
        } catch {
            hint.textContent =
                "Die Sitzung konnte nicht verlängert werden. Bitte speichern Sie Ihre Arbeit.";
        }
    }

    // Whenever the hint appears or changes its height, sigma.css needs it for the space that stays
    // free above whatever the browser scrolls to.
    new ResizeObserver(() => {
        const height = `${section.offsetHeight}px`;
        document.documentElement.style.setProperty("--sitzung-height", height);
        uncoverFocus();
    }).observe(section);
    form.addEventListener("focusin", (event) => {
        focusedBefore = event.relatedTarget;
    });
    form.addEventListener("submit", extend);
    // Timers do not run while the computer sleeps.
    document.addEventListener("visibilitychange", () => {
        if (!document.hidden) check();
    });
    check();
})();
