function selectTab(tab, tabs) {
  for (const candidate of tabs) {
    const selected = candidate === tab;
    candidate.setAttribute("aria-selected", selected);
    candidate.tabIndex = selected ? 0 : -1;
    document.getElementById(candidate.getAttribute("aria-controls")).hidden = !selected;
  }
}

for (const tabList of document.querySelectorAll("[role=tablist]")) {
  const tabs = [...tabList.querySelectorAll(":scope > [role=tab]")];
  const enabled = tabs.filter(tab => !tab.disabled);
  for (const [index, tab] of enabled.entries()) {
    tab.addEventListener("click", () => selectTab(tab, tabs));
    tab.addEventListener("keydown", (event) => {
      let target;
      switch (event.key) {
        case "ArrowRight": target = (index + 1) % enabled.length; break;
        case "ArrowLeft": target = (index + enabled.length - 1) % enabled.length; break;
        case "Home": target = 0; break;
        case "End": target = enabled.length - 1; break;
        default: return;
      }
      event.preventDefault();
      selectTab(enabled[target], tabs);
      enabled[target].focus();
    });
  }
}
