/*
 * Small dependency-free admin page. Authentication is performed through the
 * gateway; the access token is kept in memory only and never logged.
 */
// Local runs call the local gateway; the deployed page (Vercel) calls the public gateway on the VPS.
const LOCAL_HOSTS = ["localhost", "127.0.0.1"];
const API_ROOT = LOCAL_HOSTS.includes(window.location.hostname)
  ? "http://localhost:8080"
  : "https://159-173-84-247.sslip.io";
const faultTypes = ["BANQUE_LENTE", "BANQUE_INDISPONIBLE", "REPONSE_PERDUE", "MESSAGE_DUPLIQUE"];
let currentPage = 0;
let totalPages = 0;
let accessToken = "";

const $ = (id) => document.getElementById(id);

function showMessage(text, kind = "") {
  const element = $("journal-message");
  element.textContent = text;
  element.className = `message ${kind}`.trim();
}

function showLogin(message = "", kind = "") {
  accessToken = "";
  $("admin-content").hidden = true;
  $("login-panel").hidden = false;
  const element = $("login-message");
  element.textContent = message;
  element.className = `message ${kind}`.trim();
}

function showAdmin() {
  $("login-panel").hidden = true;
  $("admin-content").hidden = false;
}

async function api(path, options = {}) {
  const headers = {
    "Accept": "application/json",
    ...(options.headers || {}),
    ...(accessToken ? { "Authorization": `Bearer ${accessToken}` } : {})
  };
  const response = await fetch(`${API_ROOT}${path}`, {
    ...options,
    headers
  });
  if (response.status === 401) {
    showLogin("Session expirée. Veuillez vous reconnecter.", "error");
    throw new Error("Session expirée");
  }
  if (response.status === 403) {
    throw new Error("Accès réservé au rôle ENSEIGNANT.");
  }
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

async function login(event) {
  event.preventDefault();
  const button = $("login-button");
  const message = $("login-message");
  button.disabled = true;
  message.textContent = "";
  message.className = "message";

  try {
    const response = await fetch(`${API_ROOT}/api/auth/login`, {
      method: "POST",
      headers: { "Accept": "application/json", "Content-Type": "application/json" },
      body: JSON.stringify({
        phoneNumber: $("phone-number").value.trim(),
        password: $("password").value
      })
    });
    if (response.status === 401) {
      showLogin("Téléphone ou mot de passe incorrect.", "error");
      return;
    }
    if (response.status === 403) {
      showLogin("Accès réservé au rôle ENSEIGNANT.", "error");
      return;
    }
    if (!response.ok) {
      throw new Error(`HTTP ${response.status}`);
    }
    const result = await response.json();
    if (typeof result.accessToken !== "string" || result.accessToken.length === 0) {
      throw new Error("Réponse de connexion invalide");
    }
    accessToken = result.accessToken;
    $("password").value = "";
    showAdmin();
    await Promise.all([loadFaults(), loadJournal()]);
  } catch (error) {
    accessToken = "";
    message.textContent = `Connexion impossible : ${error.message}`;
    message.className = "message error";
  } finally {
    button.disabled = false;
  }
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
$("login-form").addEventListener("submit", login);
$("journal-filters").addEventListener("submit", (event) => {
  event.preventDefault();
  currentPage = 0;
  loadJournal();
});
$("previous-page").addEventListener("click", () => { currentPage -= 1; loadJournal(); });
$("next-page").addEventListener("click", () => { currentPage += 1; loadJournal(); });

showLogin();
