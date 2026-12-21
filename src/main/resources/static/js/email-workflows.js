document.addEventListener("DOMContentLoaded", () => {
  const stepTemplate = document.getElementById("workflow-step-template");
  if (!(stepTemplate instanceof HTMLTemplateElement)) return;

  // Delay in minutes applies only to steps without a fixed send time.
  const syncMinutes = (row) => {
    const sendTime = row.querySelector("[data-step-send-time]");
    const minutes = row.querySelector("[data-step-delay-minutes]");
    if (!(sendTime instanceof HTMLInputElement) || !(minutes instanceof HTMLInputElement)) return;
    const fixedTime = sendTime.value !== "";
    if (fixedTime) minutes.value = "0";
    minutes.readOnly = fixedTime;
    minutes.classList.toggle("bg-body-secondary", fixedTime);
  };

  document.querySelectorAll("[data-workflow-form]").forEach((form) => {
    const stepList = form.querySelector("[data-workflow-step-list]");
    stepList?.querySelectorAll("[data-workflow-step]").forEach(syncMinutes);
    form.querySelector("[data-add-workflow-step]")?.addEventListener("click", () => {
      const fragment = stepTemplate.content.cloneNode(true);
      const row = fragment.querySelector("[data-workflow-step]");
      stepList?.append(fragment);
      if (row) syncMinutes(row);
    });
    form.addEventListener("input", (event) => {
      const target = event.target;
      if (target instanceof HTMLElement && target.matches("[data-step-send-time]")) {
        const row = target.closest("[data-workflow-step]");
        if (row) syncMinutes(row);
      }
    });
    form.addEventListener("click", (event) => {
      const target = event.target;
      if (!(target instanceof HTMLElement)) return;
      const row = target.closest("[data-workflow-step]");
      if (target.matches("[data-remove-workflow-step]")) {
        const rows = stepList?.querySelectorAll("[data-workflow-step]") ?? [];
        if (rows.length > 1) row?.remove();
      } else if (target.matches("[data-preview-workflow-step]")) {
        const select = row?.querySelector("select[name='templateId']");
        if (select instanceof HTMLSelectElement && select.value) {
          window.open(`/admin/email-workflows/preview/${encodeURIComponent(select.value)}`, "_blank", "noopener");
        }
      }
    });
  });
});
