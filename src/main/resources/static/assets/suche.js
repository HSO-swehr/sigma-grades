// The Enter key in a search field presses the button next to the field. Otherwise it would use the
// first button of the form, which belongs to no field. Without JavaScript that is what happens.
document.addEventListener("keydown", (event) => {
    const button = document.getElementById(event.target.dataset?.enter);
    // While somebody composes a character, the Enter key only ends that.
    if (!button || event.key !== "Enter" || event.isComposing) return;
    event.preventDefault();
    button.click();
});
