/*
 * Small dependency-free admin page. It must be served behind the gateway so the
 * gateway can authenticate the ENSEIGNANT role and attach the trusted identity.
 */
const API_ROOT = "";
const faultTypes = ["BANQUE_LENTE", "BANQUE_INDISPONIBLE", "REPONSE_PERDUE", "MESSAGE_DUPLIQUE"];
let currentPage = 0;
let totalPages = 0;

const $ = (id) => document.getElementById(id);

function showMessage(text, kind = "") {
  const element = $("journal-message");
  element.textContent = text;
  element.className = `message ${kind}`.trim();
}

async function api(path, options = {}) {
  const response = await fetch(`${API_ROOT}${path}`, {
    ...options,
    headers: { "Accept": "application/json", ...(options.headers || {}) }
  });
  if (!response.ok) {
    let detail = `HTTP ${response.status}`;
    try {
      const problem = await response.json();
      detail = problem.detail || problem.title || detail;
    } catch (_) { /* Keep the HTTP status when the body is not JSON. */ }
    throw new Error(detail);
  }
  return response.json();
}

function renderFaults(state) {
  const current = new Map((state.faults || []).map((fault) => [fault.type, fault]));
  $("faults").innerHTML = faultTypes.map((type) => {
    const fault = current.get(type) || { enabled: false, delayMs: 0 };
    const delay = type === "BANQUE_LENTE" ? `
      <label class="delay-field">
        <span>Délai (ms)</span>
        <input class="delay" type="number" min="0" max="10000" value="${fault.delayMs || 0}">
      </label>` : "";
    return `<article class="fault-card" data-fault="${type}">
      <h3>${type}</h3>
      <label><input class="enabled" type="checkbox" ${fault.enabled ? "checked" : ""}> Activée</label>
      ${delay}
      <button class="primary save-fault" type="button">Enregistrer</button>
    </article>`;
  }).join("");

  document.querySelectorAll(".save-fault").forEach((button) => {
    button.addEventListener("click", () => saveFault(button.closest(".fault-card")));
  });
}

async function loadFaults() {
  try {
    renderFaults(await api("/api/admin/fault-mode"));
  } catch (error) {
    $("faults").innerHTML = `<p class="message error">Impossible de charger le mode panne : ${escapeHtml(error.message)}</p>`;
  }
}

async function saveFault(card) {
  const type = card.dataset.fault;
  const enabled = card.querySelector(".enabled").checked;
  const delay = card.querySelector(".delay");
  const body = { enabled };
  if (delay) body.delayMs = Number(delay.value);
  try {
    renderFaults(await api(`/api/admin/fault-mode/${type}`, {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body)
    }));
    showMessage(`Mode ${type} mis à jour.`, "success");
  } catch (error) {
    showMessage(`Impossible de modifier ${type} : ${error.message}`, "error");
  }
}

async function resetFaults() {
  try {
    renderFaults(await api("/api/admin/fault-mode", { method: "DELETE" }));
    showMessage("Toutes les pannes sont désactivées.", "success");
  } catch (error) {
    showMessage(`Impossible de réinitialiser les pannes : ${error.message}`, "error");
  }
}

function journalPath() {
  const params = new URLSearchParams({ page: String(currentPage), size: $("size").value });
  const transactionId = $("transaction-id").value.trim();
  const status = $("status").value;
  if (transactionId) params.set("transactionId", transactionId);
  if (status) params.set("status", status);
  return `/api/admin/fault-mode/journal?${params}`;
}

function renderJournal(page) {
  totalPages = page.totalPages || 0;
  $("page-label").textContent = `Page ${page.page + 1} / ${Math.max(totalPages, 1)}`;
  $("previous-page").disabled = currentPage <= 0;
  $("next-page").disabled = totalPages === 0 || currentPage + 1 >= totalPages;
  $("journal-body").innerHTML = (page.content || []).map((line) => `<tr>
    <td>${formatDate(line.receivedAt)}</td>
    <td title="${escapeHtml(line.transactionId)}">${escapeHtml(line.transactionId)}</td>
    <td>${escapeHtml(line.maskedPan || "—")}</td>
    <td>${escapeHtml(String(line.amountMinor))} ${escapeHtml(line.currency || "")}</td>
    <td><span class="status ${escapeHtml(line.status)}">${escapeHtml(line.status)}</span></td>
    <td>${escapeHtml(line.fraudDecision || "—")}</td>
    <td>${line.issuerLatencyMs == null ? "—" : `${line.issuerLatencyMs} ms`}</td>
    <td>${line.reversalSent ? "Oui" : "Non"}</td>
    <td>${escapeHtml(line.fault || "—")}</td>
  </tr>`).join("") || `<tr><td colspan="9">Aucune transaction trouvée.</td></tr>`;
}

async function loadJournal() {
  try {
    renderJournal(await api(journalPath()));
    showMessage("");
  } catch (error) {
    showMessage(`Impossible de charger le journal : ${error.message}`, "error");
  }
}

function escapeHtml(value) {
  return String(value).replace(/[&<>'"]/g, (character) => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", "'": "&#39;", '"': "&quot;"
  }[character]));
}

function formatDate(value) {
  if (!value) return "—";
  const date = new Date(value);
  return Number.isNaN(date.valueOf()) ? escapeHtml(value) : date.toLocaleString("fr-FR");
}

$("reset-faults").addEventListener("click", resetFaults);
$("journal-filters").addEventListener("submit", (event) => {
  event.preventDefault();
  currentPage = 0;
  loadJournal();
});
$("previous-page").addEventListener("click", () => { currentPage -= 1; loadJournal(); });
$("next-page").addEventListener("click", () => { currentPage += 1; loadJournal(); });

loadFaults();
loadJournal();
