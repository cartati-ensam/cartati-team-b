/*
 * Small dependency-free admin page. Authentication is performed through the
 * gateway; the access token is kept in memory only and never logged.
 */
// Local runs call the local gateway; the deployed page (Vercel) calls the public gateway on the VPS.
const LOCAL_HOSTS = ["localhost", "127.0.0.1"];
const API_ROOT = LOCAL_HOSTS.includes(window.location.hostname)
  ? "http://localhost:8080"
  : "https://159-173-84-247.sslip.io";
const FAULT_API = "/api/admin/fault-mode";

/** The switch gives up on the bank after 3 s (ADR-0002): the delay matters only around this limit. */
const SWITCH_TIMEOUT_MS = 3000;
const DEFAULT_DELAY_MS = 4000;
const LIVE_EVERY_MS = 5000;

const FAULTS = [
  { type: "BANQUE_LENTE", name: "Banque lente", wire: "slow",
    text: "La banque met trop de temps à répondre au switch.",
    icon: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>' },
  { type: "BANQUE_INDISPONIBLE", name: "Banque indisponible", wire: "down",
    text: "La banque est hors service : le switch ne peut pas la joindre.",
    expect: "Paiement refusé, sans reversal : la banque n’a rien reçu.",
    icon: '<path d="M12 3v8"/><path d="M6.3 7a8 8 0 1 0 11.4 0"/>' },
  { type: "REPONSE_PERDUE", name: "Réponse perdue", wire: "lost",
    text: "La banque reçoit le paiement et répond, mais sa réponse se perd.",
    expect: "Paiement refusé. Un reversal libère l’argent réservé.",
    icon: '<path d="M3 6h18v12H3z"/><path d="M3 7l9 6 9-6"/><path d="M4 21L20 3"/>' },
  { type: "MESSAGE_DUPLIQUE", name: "Message dupliqué", wire: "double",
    text: "Le même paiement est envoyé deux fois à la banque.",
    expect: "Résultat normal, et un seul débit pour le client.",
    icon: '<rect x="8" y="8" width="12" height="12" rx="3"/><path d="M4 16V7a3 3 0 0 1 3-3h9"/>' }
];
const FAULT_BY_TYPE = new Map(FAULTS.map((fault) => [fault.type, fault]));

const STATUS_LABELS = {
  EN_ATTENTE: "En attente", OTP_REQUIRED: "Code requis", AUTORISEE: "Autorisée", REFUSEE: "Refusée",
  ANNULEE: "Annulée", CAPTUREE: "Encaissée", REMBOURSEE: "Remboursée"
};
const REFUSAL_LABELS = {
  SOLDE_INSUFFISANT: "Solde insuffisant", CARTE_BLOQUEE: "Carte bloquée", CARTE_EXPIREE: "Carte expirée",
  PLAFOND_DEPASSE: "Plafond dépassé", OTP_INVALIDE: "Code invalide ou expiré", SUSPICION_FRAUDE: "Suspicion de fraude",
  BANQUE_INDISPONIBLE: "Banque indisponible", CVV_INVALIDE: "CVV incorrect", CARTE_INCONNUE: "Carte inconnue"
};
const UUID = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;

let accessToken = "";
let currentPage = 0;
let totalPages = 0;
let statusFilter = "";
let slowDelayMs = DEFAULT_DELAY_MS;
let knownIds = new Set();
let journalRequest = 0;
let liveTimer = 0;
let toastTimer = 0;

const $ = (id) => document.getElementById(id);

/* ── Messages and session ─────────────────────────────────────────────── */

function toast(text, kind = "") {
  const element = $("toast");
  element.textContent = text;
  element.className = `toast show ${kind}`.trim();
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => element.classList.remove("show"), 3500);
}

function showLogin(message = "") {
  accessToken = "";
  setLive(false);
  journalRequest += 1;   // an answer still on its way is ignored
  knownIds = new Set();
  $("faults").replaceChildren();
  $("journal-body").replaceChildren();
  $("admin-content").hidden = true;
  $("login-panel").hidden = false;
  $("login-message").textContent = message;
}

async function problemDetail(response) {
  try {
    const problem = await response.json();
    return problem.detail || problem.title || "";
  } catch (_) {
    return "";   // the body is not JSON
  }
}

async function api(path, options = {}) {
  const response = await fetch(`${API_ROOT}${path}`, {
    ...options,
    headers: { "Accept": "application/json", ...(options.headers || {}), "Authorization": `Bearer ${accessToken}` }
  });
  if (response.status === 401) {
    showLogin("Session expirée. Reconnectez-vous.");
    throw new Error("session expirée");
  }
  if (response.status === 403) {
    showLogin("Ce compte n’est pas un compte enseignant.");
    throw new Error("accès refusé");
  }
  if (!response.ok) {
    throw new Error(await problemDetail(response) || `erreur ${response.status}`);
  }
  return response.json();
}

async function login(event) {
  event.preventDefault();
  const button = $("login-button");
  button.disabled = true;
  button.textContent = "Connexion…";
  $("login-message").textContent = "";
  try {
    const response = await fetch(`${API_ROOT}/api/auth/login`, {
      method: "POST",
      headers: { "Accept": "application/json", "Content-Type": "application/json" },
      body: JSON.stringify({
        phoneNumber: $("phone-number").value.replace(/\s/g, ""),
        password: $("password").value
      })
    });
    if (!response.ok) {
      const detail = await problemDetail(response);
      $("login-message").textContent = response.status === 401
        ? "Téléphone ou mot de passe incorrect."
        : detail || `Connexion impossible (erreur ${response.status}).`;
      return;
    }
    const result = await response.json();
    if (typeof result.accessToken !== "string" || result.accessToken.length === 0) {
      throw new Error("réponse invalide");
    }
    accessToken = result.accessToken;
    $("password").value = "";
    currentPage = 0;
    $("login-panel").hidden = true;
    $("admin-content").hidden = false;
    await Promise.all([loadFaults(), loadJournal()]);
  } catch (_) {
    accessToken = "";
    $("login-message").textContent = "Service de connexion indisponible. Réessayez dans un instant.";
  } finally {
    button.disabled = false;
    button.textContent = "Se connecter";
  }
}

/* ── Faults ───────────────────────────────────────────────────────────── */

const seconds = (ms) => `${(ms / 1000).toLocaleString("fr-FR", { minimumFractionDigits: 1 })} s`;

function slowExpectation(ms) {
  return ms >= SWITCH_TIMEOUT_MS
    ? "Le switch abandonne à 3 s : paiement refusé et reversal."
    : "Moins de 3 s : paiement plus lent, mais traité normalement.";
}

function renderFaults(state) {
  const current = new Map((state.faults || []).map((fault) => [fault.type, fault]));
  const slow = current.get("BANQUE_LENTE");
  if (slow && slow.enabled) slowDelayMs = slow.delayMs;   // a disabled fault always comes back with 0

  // Built once, then updated in place: the switch keeps the keyboard focus and its animation.
  if (!$("faults").querySelector(".fault")) {
    $("faults").innerHTML = FAULTS.map((fault) => `<article class="glass fault" data-fault="${fault.type}">
      <div class="fault-top">
        <span class="fault-ico" aria-hidden="true"><svg viewBox="0 0 24 24">${fault.icon}</svg></span>
        <span class="switch"><input class="enabled" type="checkbox" role="switch" aria-label="${fault.name}"><span></span></span>
      </div>
      <h3>${fault.name}</h3>
      <p>${fault.text}</p>
      ${fault.type === "BANQUE_LENTE" ? `<label class="delay">
        <div><span>Délai de réponse</span><output></output></div>
        <input class="delay-input" type="range" min="0" max="10000" step="500" aria-label="Délai de réponse de la banque">
      </label>` : ""}
      <div class="expect"><b>Ce qui doit se passer</b><span>${fault.expect || ""}</span></div>
    </article>`).join("");
  }

  document.querySelectorAll(".fault").forEach((card) => {
    const enabled = Boolean((current.get(card.dataset.fault) || {}).enabled);
    card.classList.toggle("on", enabled);
    card.querySelector(".enabled").checked = enabled;
  });
  document.querySelector(".delay-input").value = slowDelayMs;
  renderDelay();
  renderHero(FAULTS.filter((fault) => (current.get(fault.type) || {}).enabled));
}

function renderDelay() {
  const card = document.querySelector('[data-fault="BANQUE_LENTE"]');
  const ms = Number(card.querySelector(".delay-input").value);
  card.querySelector("output").textContent = seconds(ms);
  card.querySelector(".delay-input").setAttribute("aria-valuetext", seconds(ms));
  card.querySelector(".expect span").textContent = slowExpectation(ms);
}

function renderHero(active) {
  const names = active.map((fault) => fault.type === "BANQUE_LENTE" ? `${fault.name} (${seconds(slowDelayMs)})` : fault.name);
  $("hero").classList.toggle("alert", active.length > 0);
  $("hero-state-text").textContent = active.length === 0 ? "Aucune panne active"
    : active.length === 1 ? "1 panne active" : `${active.length} pannes actives`;
  $("hero-title").textContent = active.length === 0 ? "Le réseau fonctionne normalement" : names.join(" + ");
  $("hero-detail").textContent = active.length === 0
    ? "Activez une panne, lancez un paiement depuis la boutique, puis observez le résultat dans le journal."
    : "Tous les paiements sont concernés. Pensez à tout désactiver à la fin du test.";
  // An unreachable bank hides the other faults: the switch does not even call it.
  const down = active.some((fault) => fault.wire === "down");
  $("bank-wire").className = `wire ${down ? "down" : active.map((fault) => fault.wire).join(" ")}`.trim();
  $("bank-node").classList.toggle("off", down);
  $("reset-faults").disabled = active.length === 0;
}

async function loadFaults() {
  try {
    renderFaults(await api(FAULT_API));
  } catch (error) {
    if (!accessToken) return;   // already back on the login screen
    $("hero-state-text").textContent = "État inconnu";
    $("hero-title").textContent = "Impossible de lire les pannes";
    $("hero-detail").textContent = `${error.message}. Rechargez la page pour réessayer.`;
  }
}

/** One change at a time: each answer carries the state of the four faults. */
async function changeFaults(request, success) {
  const inputs = document.querySelectorAll(".fault input");
  const focused = document.activeElement;
  inputs.forEach((input) => { input.disabled = true; });
  $("reset-faults").disabled = true;
  try {
    renderFaults(await request());
    toast(success);
  } catch (error) {
    if (!accessToken) return;
    toast(`Modification impossible : ${error.message}`, "error");
    await loadFaults();         // the switches go back to what the server really applies
  } finally {
    inputs.forEach((input) => { input.disabled = false; });
    if (focused instanceof HTMLElement && focused.isConnected) focused.focus();
  }
}

function saveFault(type, enabled) {
  const body = { enabled };
  if (type === "BANQUE_LENTE") {
    slowDelayMs = Number(document.querySelector(".delay-input").value);
    body.delayMs = slowDelayMs;
  }
  return changeFaults(() => api(`${FAULT_API}/${type}`, {
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body)
  }), `${FAULT_BY_TYPE.get(type).name} : ${enabled ? "panne activée" : "panne désactivée"}`);
}

/* ── Journal ──────────────────────────────────────────────────────────── */

function journalPath() {
  const params = new URLSearchParams({ page: String(currentPage), size: $("size").value });
  const transactionId = $("transaction-id").value.trim();
  if (transactionId) params.set("transactionId", transactionId);
  if (statusFilter) params.set("status", statusFilter);
  return `${FAULT_API}/journal?${params}`;
}

/** Integer cents to "1 299,00 MAD": no floating-point arithmetic on money. */
function formatAmount(minor, currency) {
  const cents = Math.abs(minor) % 100;
  const units = (Math.abs(minor) - cents) / 100;
  return `${minor < 0 ? "-" : ""}${units.toLocaleString("fr-FR")},${String(cents).padStart(2, "0")} ${currency || ""}`.trim();
}

const none = '<span class="none">—</span>';

function journalRow(line, fresh) {
  const id = escapeHtml(line.transactionId);
  const fault = line.fault && (FAULT_BY_TYPE.get(line.fault)?.name || line.fault);
  return `<tr class="${fresh ? "fresh" : ""}">
    <td class="n c-date">${formatDate(line.receivedAt)}</td>
    <td class="c-tx"><button class="copy" type="button" data-id="${id}" title="${id} · cliquer pour copier">${id.slice(0, 8)}…</button></td>
    <td class="n c-card">${escapeHtml(line.maskedPan || "—")}</td>
    <td class="c-amt r">${escapeHtml(formatAmount(line.amountMinor, line.currency))}</td>
    <td class="c-stat"><span class="pill ${escapeHtml(line.status)}">${escapeHtml(STATUS_LABELS[line.status] || line.status)}</span>${
      line.refusalCode ? `<span class="why" title="${escapeHtml(line.refusalCode)}">${escapeHtml(REFUSAL_LABELS[line.refusalCode] || line.refusalCode)}</span>` : ""}</td>
    <td class="c-extra" data-label="Fraude">${line.fraudDecision
      ? `<span class="pill ${escapeHtml(line.fraudDecision)}">${line.fraudDecision === "ALLOW" ? "Accepté" : line.fraudDecision === "DENY" ? "Bloqué" : escapeHtml(line.fraudDecision)}</span>` : none}</td>
    <td class="c-extra r" data-label="Temps banque">${line.issuerLatencyMs == null ? none : `<span class="n">${Number(line.issuerLatencyMs)} ms</span>`}</td>
    <td class="c-extra" data-label="Reversal">${line.reversalSent ? '<span class="pill fault-pill">Envoyé</span>' : none}</td>
    <td class="c-extra" data-label="Panne">${fault ? `<span class="pill fault-pill" title="${escapeHtml(line.fault)}">${escapeHtml(fault)}</span>` : none}</td>
  </tr>`;
}

function renderJournal(page, live) {
  const lines = page.content || [];
  totalPages = page.totalPages || 0;
  $("page-label").textContent = `${page.page + 1} / ${Math.max(totalPages, 1)}`;
  $("previous-page").disabled = currentPage <= 0;
  $("next-page").disabled = currentPage + 1 >= totalPages;
  $("journal-count").textContent = `${page.totalElements} transaction${page.totalElements > 1 ? "s" : ""}, de la plus récente à la plus ancienne`;
  $("journal-body").innerHTML = lines.map((line) => journalRow(line, live && !knownIds.has(line.transactionId))).join("")
    || '<tr><td class="empty" colspan="9">Aucune transaction ne correspond à cette recherche.</td></tr>';
  lines.forEach((line) => knownIds.add(line.transactionId));
}

async function loadJournal(live = false) {
  const transactionId = $("transaction-id").value.trim();
  if (transactionId && !UUID.test(transactionId)) {
    $("journal-message").textContent = "Collez l’identifiant complet de la transaction (36 caractères).";
    return;
  }
  const request = ++journalRequest;
  if (!live) document.querySelector(".table-wrap").classList.add("loading");
  try {
    const page = await api(journalPath());
    if (request !== journalRequest) return;   // a newer search was started meanwhile
    renderJournal(page, live);
    $("journal-message").textContent = "";
  } catch (error) {
    if (request === journalRequest && accessToken) {
      $("journal-message").textContent = `Impossible de charger le journal : ${error.message}.`;
    }
  } finally {
    if (request === journalRequest) document.querySelector(".table-wrap").classList.remove("loading");
  }
}

function searchJournal() {
  currentPage = 0;
  return loadJournal();
}

function setLive(on) {
  clearInterval(liveTimer);
  $("live").checked = on;
  if (on) {
    liveTimer = setInterval(() => { if (!document.hidden) loadJournal(true); }, LIVE_EVERY_MS);
    loadJournal(true);
  }
}

/* ── Helpers ──────────────────────────────────────────────────────────── */

function escapeHtml(value) {
  return String(value).replace(/[&<>'"]/g, (character) => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", "'": "&#39;", '"': "&quot;"
  }[character]));
}

function formatDate(value) {
  if (!value) return "—";
  const date = new Date(value);
  return Number.isNaN(date.valueOf()) ? escapeHtml(value)
    : date.toLocaleString("fr-FR", { day: "2-digit", month: "2-digit", hour: "2-digit", minute: "2-digit", second: "2-digit" });
}

/* ── Events ───────────────────────────────────────────────────────────── */

$("login-form").addEventListener("submit", login);
$("logout").addEventListener("click", () => showLogin());
$("reset-faults").addEventListener("click", () =>
  changeFaults(() => api(FAULT_API, { method: "DELETE" }), "Toutes les pannes sont désactivées"));
$("faults").addEventListener("input", (event) => {
  if (event.target.matches(".delay-input")) renderDelay();
});
$("faults").addEventListener("change", (event) => {
  const card = event.target.closest(".fault");
  const enabled = card.querySelector(".enabled").checked;
  if (event.target.matches(".enabled")) {
    saveFault(card.dataset.fault, enabled);
  } else if (enabled) {
    saveFault(card.dataset.fault, true);   // new delay, applied at once when the fault is active
  } else {
    slowDelayMs = Number(event.target.value);
  }
});

$("status-chips").innerHTML = [["", "Tous"], ...Object.entries(STATUS_LABELS)]
  .map(([value, label]) => `<button class="chip" type="button" data-status="${value}" aria-pressed="${value === ""}">${label}</button>`).join("");
$("status-chips").addEventListener("click", (event) => {
  const chip = event.target.closest(".chip");
  if (!chip) return;
  statusFilter = chip.dataset.status;
  document.querySelectorAll(".chip").forEach((other) => other.setAttribute("aria-pressed", String(other === chip)));
  searchJournal();
});
$("journal-filters").addEventListener("submit", (event) => { event.preventDefault(); searchJournal(); });
$("transaction-id").addEventListener("search", searchJournal);   // the cross that empties the field
$("size").addEventListener("change", searchJournal);
$("refresh").addEventListener("click", () => loadJournal());
$("live").addEventListener("change", (event) => setLive(event.target.checked));
$("previous-page").addEventListener("click", () => { currentPage -= 1; loadJournal(); });
$("next-page").addEventListener("click", () => { currentPage += 1; loadJournal(); });
$("journal-body").addEventListener("click", async (event) => {
  const button = event.target.closest(".copy");
  if (!button) return;
  try {
    await navigator.clipboard.writeText(button.dataset.id);
    toast("Identifiant copié");
  } catch (_) {
    toast("Copie refusée par le navigateur", "error");
  }
});

showLogin();
