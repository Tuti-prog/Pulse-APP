import { initializeApp } from "https://www.gstatic.com/firebasejs/11.6.1/firebase-app.js";
import {
  getAuth,
  GoogleAuthProvider,
  onAuthStateChanged,
  signInWithPopup,
  signInWithRedirect,
  getRedirectResult,
  reauthenticateWithPopup,
  signOut,
} from "https://www.gstatic.com/firebasejs/11.6.1/firebase-auth.js";
import {
  initializeFirestore,
  collection,
  doc,
  addDoc,
  setDoc,
  updateDoc,
  deleteDoc,
  writeBatch,
  onSnapshot,
  query,
  orderBy,
  serverTimestamp,
} from "https://www.gstatic.com/firebasejs/11.6.1/firebase-firestore.js";

import { FIREBASE_CONFIG, FIRESTORE_DATABASE_ID } from "./firebase-config.js?v=3";
import { parseQuickCapture } from "./parser.js?v=3";
import {
  WORKSPACE_SCOPES,
  loadStoredWorkspaceToken,
  saveWorkspaceToken,
  clearWorkspaceToken,
  getSavedSheetUrl,
  saveSheetUrl,
  listCalendarEvents,
  createCalendarEvent,
  updateCalendarEvent,
  deleteCalendarEvent,
  listGoogleTasks,
  createGoogleTask,
  exportToGoogleSheets,
} from "./google-workspace.js?v=3";

// ==================== CONSTANTES Y METADATA ====================
const STORAGE_OVERRIDE_KEY = "pulso_web_firebase_override";
const LOCATION_KEY = "pulso_web_location";
const RING_CIRCUMFERENCE = 113.1;
const DEFAULT_COORDS = { lat: -34.6037, lon: -58.3816, label: "Buenos Aires" };

const EXPENSE_CATEGORIES = [
  { key: "COMIDA", label: "Comida", color: "#2EE59D" },
  { key: "TRANSPORTE", label: "Transporte", color: "#64B5F6" },
  { key: "SERVICIOS", label: "Servicios", color: "#FFB74D" },
  { key: "COMPRAS", label: "Compras", color: "#A78BFA" },
  { key: "SALUD", label: "Salud", color: "#FF6B6B" },
  { key: "OCIO", label: "Ocio", color: "#38BDF8" },
  { key: "OTROS", label: "Otros", color: "#97A3B8" },
];

const PRIORITY_META = {
  HIGH: { label: "Alta", cls: "badge-coral" },
  MEDIUM: { label: "Media", cls: "badge-amber" },
  LOW: { label: "Baja", cls: "badge-slate" },
};

const ROUTINE_LABELS = {
  DIARIO: "Diario",
  TRABAJO: "Trabajo",
  SALIDA: "Salida",
};

const STARTER_MATERIALS = [
  { name: "Llaves", category: "Esenciales", routineGroup: "DIARIO", essential: true },
  { name: "Billetera / DNI", category: "Esenciales", routineGroup: "DIARIO", essential: true },
  { name: "Celular y cargador", category: "Tecnología", routineGroup: "DIARIO", essential: true },
  { name: "Botella de agua", category: "Salud", routineGroup: "DIARIO", essential: false },
  { name: "Auriculares", category: "Tecnología", routineGroup: "TRABAJO", essential: false },
  { name: "Notebook", category: "Trabajo", routineGroup: "TRABAJO", essential: true },
  { name: "SUBE / Tarjetas", category: "Transporte", routineGroup: "SALIDA", essential: true },
  { name: "Paraguas / Abrigo", category: "Clima", routineGroup: "SALIDA", essential: false },
];

const RATE_LABELS = { MEP: "MEP", BLUE: "Blue", OFICIAL: "Oficial" };

// ==================== ESTADO GLOBAL ====================
const state = {
  app: null,
  auth: null,
  db: null,
  user: null,
  unsubs: [],

  tab: "hoy",
  tareasSubtab: "tareas", // "tareas" | "materiales"
  expenseFilter: "ALL",
  rateKind: "MEP",
  materialFilter: "ALL",
  selectedDayKey: dayKeyOf(new Date()),

  expenses: [],
  tasks: [],
  materials: [],
  prefsExists: false,
  prefs: {
    primaryCurrency: "ARS",
    morningBriefEnabled: true,
    morningBriefHour: 8,
    morningBriefMinute: 0,
  },

  rates: {
    OFICIAL: 0,
    MEP: 0,
    BLUE: 0,
    updatedAt: 0,
    loading: false,
  },

  weather: {
    loaded: false,
    loading: false,
    locationLabel: DEFAULT_COORDS.label,
    tempNow: null,
    tempMin: null,
    tempMax: null,
    rainProb: 0,
    weatherCode: 0,
    description: "",
    advice: "",
  },

  workspace: {
    token: "",
    scopes: [],
    expiresAt: 0,
    events: [],
    loadingEvents: false,
    eventsError: "",
    lastSyncedAt: 0,
  },

  speaking: false,
  listening: false,
  recognition: null,
  lastUndo: null,
  undoTimer: null,
  snackTimer: null,
};

// ==================== HELPERS SEGUROS ====================
function $(id) {
  return document.getElementById(id);
}

function el(tag, attrs = {}, ...children) {
  const node = document.createElement(tag);
  if (attrs) {
    for (const [key, value] of Object.entries(attrs)) {
      if (value === null || value === undefined || value === false) continue;
      if (key === "class") {
        node.className = String(value);
      } else if (key === "style" && typeof value === "object") {
        Object.assign(node.style, value);
      } else if (key.startsWith("on") && typeof value === "function") {
        node.addEventListener(key.slice(2).toLowerCase(), value);
      } else if (key === "text") {
        node.textContent = String(value);
      } else if (value === true) {
        node.setAttribute(key, "");
      } else {
        node.setAttribute(key, String(value));
      }
    }
  }
  for (const child of children.flat()) {
    if (child === null || child === undefined || child === false) continue;
    node.appendChild(
      child instanceof Node ? child : document.createTextNode(String(child))
    );
  }
  return node;
}

function svgIcon(paths, size = 18, color = "currentColor", strokeWidth = 2) {
  const ns = "http://www.w3.org/2000/svg";
  const svg = document.createElementNS(ns, "svg");
  svg.setAttribute("width", String(size));
  svg.setAttribute("height", String(size));
  svg.setAttribute("viewBox", "0 0 24 24");
  svg.setAttribute("fill", "none");
  svg.setAttribute("stroke", color);
  svg.setAttribute("stroke-width", String(strokeWidth));
  svg.setAttribute("stroke-linecap", "round");
  svg.setAttribute("stroke-linejoin", "round");
  svg.setAttribute("aria-hidden", "true");
  for (const item of paths) {
    const [tagName, attrs] = item;
    const child = document.createElementNS(ns, tagName);
    for (const [k, v] of Object.entries(attrs)) {
      child.setAttribute(k, String(v));
    }
    svg.appendChild(child);
  }
  return svg;
}

function clear(node) {
  while (node.firstChild) node.removeChild(node.firstChild);
}

function showView(viewId) {
  for (const id of ["view-loading", "view-setup", "view-auth", "view-app"]) {
    $(id).classList.toggle("hidden", id !== viewId);
  }
}

function showSnack(message, ms = 3200) {
  const bar = $("snackbar");
  bar.textContent = String(message || "");
  bar.classList.add("show");
  clearTimeout(state.snackTimer);
  state.snackTimer = setTimeout(() => bar.classList.remove("show"), ms);
}

function dayKeyOf(date) {
  const d = date instanceof Date ? date : new Date(date);
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, "0");
  const day = String(d.getDate()).padStart(2, "0");
  return `${y}-${m}-${day}`;
}

function parseDayKey(key) {
  const [y, m, d] = key.split("-").map(Number);
  return new Date(y, (m || 1) - 1, d || 1, 0, 0, 0, 0);
}

function isSameMonth(epochMs, refDate = new Date()) {
  if (!epochMs) return false;
  const d = new Date(epochMs);
  return d.getFullYear() === refDate.getFullYear() && d.getMonth() === refDate.getMonth();
}

function toDatetimeLocalValue(epochMs) {
  const d = new Date(epochMs || Date.now());
  const pad = (n) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function toDateInputValue(epochMs) {
  if (!epochMs || epochMs <= 0) return "";
  return dayKeyOf(new Date(epochMs));
}

function formatArs(value) {
  const num = Number(value) || 0;
  return "$ " + Math.round(num).toLocaleString("es-AR");
}

function formatUsd(value) {
  const num = Number(value) || 0;
  const hasDecimals = Math.abs(num - Math.round(num)) > 0.009;
  return (
    "US$ " +
    num.toLocaleString("es-AR", {
      minimumFractionDigits: hasDecimals ? 2 : 0,
      maximumFractionDigits: 2,
    })
  );
}

function formatMoney(amount, currency) {
  return currency === "USD" ? formatUsd(amount) : formatArs(amount);
}

function formatEventTime(ev) {
  if (ev.allDay) return "Todo el día";
  const fmt = new Intl.DateTimeFormat("es-AR", { hour: "2-digit", minute: "2-digit", hour12: false });
  return `${fmt.format(new Date(ev.startEpochMillis))} – ${fmt.format(new Date(ev.endEpochMillis))}`;
}

function formatShortDate(epochMs) {
  if (!epochMs || epochMs <= 0) return "";
  return new Intl.DateTimeFormat("es-AR", { day: "numeric", month: "short" }).format(new Date(epochMs));
}

function capitalize(str) {
  const s = String(str || "").trim();
  return s ? s.charAt(0).toUpperCase() + s.slice(1) : "";
}

function getActiveRate() {
  return state.rates[state.rateKind] || state.rates.MEP || state.rates.BLUE || state.rates.OFICIAL || 0;
}

function getCategoryMeta(key) {
  return EXPENSE_CATEGORIES.find((c) => c.key === key) || EXPENSE_CATEGORIES[EXPENSE_CATEGORIES.length - 1];
}

function hasWorkspaceToken() {
  return Boolean(state.workspace.token && state.workspace.expiresAt > Date.now());
}

function hasScope(scope) {
  if (!hasWorkspaceToken()) return false;
  if (!state.workspace.scopes.length) return true;
  return state.workspace.scopes.includes(scope);
}

function mapFirebaseError(err) {
  const code = err?.code || "";
  if (code === "auth/unauthorized-domain") {
    return `Dominio no autorizado (${location.hostname}). Agregalo en Firebase Authentication → Dominios autorizados.`;
  }
  if (code === "auth/popup-closed-by-user" || code === "auth/cancelled-popup-request") {
    return "Se cerró la ventana de Google antes de completar el inicio de sesión.";
  }
  if (code === "auth/popup-blocked") {
    return "El navegador bloqueó la ventana emergente. Permití ventanas emergentes o probá de nuevo.";
  }
  if (code === "auth/network-request-failed") {
    return "Sin conexión con Google. Revisá tu internet y volvé a intentar.";
  }
  if (code === "permission-denied") {
    return "Permiso denegado por las reglas de seguridad de Firestore.";
  }
  return err?.message || "Ocurrió un error inesperado.";
}

function friendlyGoogleApiError(err, apiName) {
  if (err?.status === 401) {
    clearWorkspaceToken();
    state.workspace.token = "";
    state.workspace.scopes = [];
    state.workspace.expiresAt = 0;
    updateTopBarStatus();
    return `La sesión de ${apiName} expiró. Tocá "Conectar" para renovarla.`;
  }
  if (err?.status === 403) {
    return `No se pudo acceder a ${apiName}. Verificá haber aceptado los permisos en Google o que ${apiName} API esté habilitada en Google Cloud.`;
  }
  return err?.message || `Error al conectar con ${apiName}.`;
}

// ==================== CONFIGURACIÓN FIREBASE ====================
function getActiveFirebaseConfig() {
  let override = {};
  try {
    const raw = localStorage.getItem(STORAGE_OVERRIDE_KEY);
    if (raw) override = JSON.parse(raw) || {};
  } catch {
    override = {};
  }
  return {
    ...FIREBASE_CONFIG,
    ...(override.appId ? { appId: String(override.appId).trim() } : {}),
    ...(override.apiKey ? { apiKey: String(override.apiKey).trim() } : {}),
  };
}

function isConfigValid(cfg) {
  return Boolean(
    cfg &&
      typeof cfg.apiKey === "string" &&
      cfg.apiKey.length > 10 &&
      typeof cfg.appId === "string" &&
      cfg.appId.includes(":web:")
  );
}

function setupFormInit() {
  const cfg = getActiveFirebaseConfig();
  $("setup-api-key").value = cfg.apiKey || "";
  $("setup-app-id").value = cfg.appId && cfg.appId.includes(":web:") ? cfg.appId : "";

  $("setup-form").addEventListener("submit", (e) => {
    e.preventDefault();
    const appId = $("setup-app-id").value.trim();
    const apiKey = $("setup-api-key").value.trim();
    const errBox = $("setup-error");
    if (!appId.includes(":web:")) {
      errBox.textContent = "Pegá el appId Web (tiene ':web:', no ':android:').";
      errBox.classList.remove("hidden");
      return;
    }
    errBox.classList.add("hidden");
    try {
      localStorage.setItem(STORAGE_OVERRIDE_KEY, JSON.stringify({ appId, apiKey }));
    } catch {
      // ignore
    }
    bootFirebase();
  });
}

// ==================== AUTH Y WORKSPACE OAUTH ====================
async function handleGoogleSignIn() {
  const errBox = $("auth-error");
  const btn = $("google-signin-btn");
  errBox.classList.add("hidden");
  btn.disabled = true;

  try {
    const provider = new GoogleAuthProvider();
    provider.setCustomParameters({ prompt: "select_account" });
    await signInWithPopup(state.auth, provider);
  } catch (err) {
    if (err?.code === "auth/popup-blocked" || err?.code === "auth/operation-not-supported-in-this-environment") {
      try {
        const provider = new GoogleAuthProvider();
        provider.setCustomParameters({ prompt: "select_account" });
        await signInWithRedirect(state.auth, provider);
        return;
      } catch (redirErr) {
        errBox.textContent = mapFirebaseError(redirErr);
        errBox.classList.remove("hidden");
      }
    } else {
      errBox.textContent = mapFirebaseError(err);
      errBox.classList.remove("hidden");
    }
  } finally {
    btn.disabled = false;
  }
}

async function connectGoogleWorkspace(requestedScopes = Object.values(WORKSPACE_SCOPES)) {
  if (!state.auth?.currentUser) {
    throw new Error("Primero iniciá sesión con Google.");
  }
  const mergedScopes = Array.from(new Set([...state.workspace.scopes, ...requestedScopes]));
  const provider = new GoogleAuthProvider();
  for (const s of mergedScopes) provider.addScope(s);
  provider.setCustomParameters({ prompt: "consent" });

  let result;
  try {
    result = await reauthenticateWithPopup(state.auth.currentUser, provider);
  } catch (err) {
    if (err?.code === "auth/user-mismatch" || err?.code === "auth/requires-recent-login") {
      result = await signInWithPopup(state.auth, provider);
    } else {
      throw err;
    }
  }

  const cred = GoogleAuthProvider.credentialFromResult(result);
  const accessToken = cred?.accessToken || "";
  if (!accessToken) {
    throw new Error("Google no devolvió un token de acceso. Verificá los permisos e intentá de nuevo.");
  }
  const saved = saveWorkspaceToken(accessToken, mergedScopes, 55);
  state.workspace.token = saved.token;
  state.workspace.scopes = saved.scopes;
  state.workspace.expiresAt = saved.expiresAt;
  state.workspace.eventsError = "";
  updateTopBarStatus();
  showSnack("Google Workspace conectado");
  await refreshCalendarEvents();
  return accessToken;
}

function disconnectGoogleWorkspace() {
  clearWorkspaceToken();
  state.workspace.token = "";
  state.workspace.scopes = [];
  state.workspace.expiresAt = 0;
  state.workspace.events = [];
  state.workspace.eventsError = "";
  state.workspace.lastSyncedAt = 0;
  updateTopBarStatus();
  renderHoy();
  renderAgenda();
  showSnack("Conexión con Google Calendar cerrada en este navegador");
}

// ==================== FIRESTORE SYNC ====================
function teardownListeners() {
  for (const unsub of state.unsubs) {
    try {
      unsub();
    } catch {
      // ignore
    }
  }
  state.unsubs = [];
}

function subscribeUserData(uid) {
  teardownListeners();
  const base = ["users", uid];

  const expQ = query(collection(state.db, ...base, "expenses"), orderBy("occurredAtMillis", "desc"));
  state.unsubs.push(
    onSnapshot(
      expQ,
      (snap) => {
        state.expenses = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
        renderAll();
      },
      (err) => showSnack(mapFirebaseError(err))
    )
  );

  const taskQ = query(collection(state.db, ...base, "tasks"), orderBy("createdAt", "desc"));
  state.unsubs.push(
    onSnapshot(
      taskQ,
      (snap) => {
        state.tasks = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
        renderAll();
      },
      (err) => showSnack(mapFirebaseError(err))
    )
  );

  const matQ = query(collection(state.db, ...base, "materials"), orderBy("createdAt", "asc"));
  state.unsubs.push(
    onSnapshot(
      matQ,
      (snap) => {
        state.materials = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
        renderAll();
      },
      (err) => showSnack(mapFirebaseError(err))
    )
  );

  state.unsubs.push(
    onSnapshot(
      doc(state.db, ...base, "preferences", "settings"),
      (snap) => {
        if (snap.exists()) {
          const data = snap.data();
          state.prefsExists = true;
          state.prefs = {
            primaryCurrency: data.primaryCurrency === "USD" ? "USD" : "ARS",
            morningBriefEnabled: Boolean(data.morningBriefEnabled),
            morningBriefHour: Number.isInteger(data.morningBriefHour) ? data.morningBriefHour : 8,
            morningBriefMinute: Number.isInteger(data.morningBriefMinute) ? data.morningBriefMinute : 0,
          };
        } else {
          state.prefsExists = false;
        }
        updateTopBarStatus();
      },
      () => {
        // ignore missing prefs
      }
    )
  );
}

// ---------- CRUD Expenses ----------
async function createExpenseRecord(data) {
  const uid = state.user.uid;
  const payload = {
    userId: uid,
    title: String(data.title || "Gasto").trim().slice(0, 120),
    amount: Math.min(1_000_000_000, Math.max(0.01, Number(data.amount) || 0)),
    currency: data.currency === "USD" ? "USD" : "ARS",
    category: EXPENSE_CATEGORIES.some((c) => c.key === data.category) ? data.category : "OTROS",
    occurredAtMillis: Math.round(Number(data.occurredAtMillis) || Date.now()),
    note: String(data.note || "").trim().slice(0, 300),
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };
  const ref = await addDoc(collection(state.db, "users", uid, "expenses"), payload);
  return ref.id;
}

async function updateExpenseRecord(id, data) {
  const uid = state.user.uid;
  const payload = {
    title: String(data.title || "Gasto").trim().slice(0, 120),
    amount: Math.min(1_000_000_000, Math.max(0.01, Number(data.amount) || 0)),
    currency: data.currency === "USD" ? "USD" : "ARS",
    category: EXPENSE_CATEGORIES.some((c) => c.key === data.category) ? data.category : "OTROS",
    occurredAtMillis: Math.round(Number(data.occurredAtMillis) || Date.now()),
    note: String(data.note || "").trim().slice(0, 300),
    updatedAt: serverTimestamp(),
  };
  await updateDoc(doc(state.db, "users", uid, "expenses", id), payload);
}

async function deleteExpenseRecord(id) {
  await deleteDoc(doc(state.db, "users", state.user.uid, "expenses", id));
}

// ---------- CRUD Tasks ----------
async function createTaskRecord(data) {
  const uid = state.user.uid;
  const payload = {
    userId: uid,
    title: String(data.title || "Tarea").trim().slice(0, 160),
    notes: String(data.notes || "").trim().slice(0, 500),
    priority: PRIORITY_META[data.priority] ? data.priority : "MEDIUM",
    dueAtMillis: Math.max(0, Math.round(Number(data.dueAtMillis) || 0)),
    reminderAtMillis: Math.max(0, Math.round(Number(data.reminderAtMillis) || 0)),
    completed: Boolean(data.completed),
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };
  const ref = await addDoc(collection(state.db, "users", uid, "tasks"), payload);
  return ref.id;
}

async function updateTaskRecord(id, patch) {
  const allowed = {};
  if ("title" in patch) allowed.title = String(patch.title || "Tarea").trim().slice(0, 160);
  if ("notes" in patch) allowed.notes = String(patch.notes || "").trim().slice(0, 500);
  if ("priority" in patch) allowed.priority = PRIORITY_META[patch.priority] ? patch.priority : "MEDIUM";
  if ("dueAtMillis" in patch) allowed.dueAtMillis = Math.max(0, Math.round(Number(patch.dueAtMillis) || 0));
  if ("reminderAtMillis" in patch) allowed.reminderAtMillis = Math.max(0, Math.round(Number(patch.reminderAtMillis) || 0));
  if ("completed" in patch) allowed.completed = Boolean(patch.completed);
  allowed.updatedAt = serverTimestamp();
  await updateDoc(doc(state.db, "users", state.user.uid, "tasks", id), allowed);
}

async function deleteTaskRecord(id) {
  await deleteDoc(doc(state.db, "users", state.user.uid, "tasks", id));
}

// ---------- CRUD Materials ----------
async function createMaterialRecord(data) {
  const uid = state.user.uid;
  const payload = {
    userId: uid,
    name: String(data.name || "Material").trim().slice(0, 120),
    category: String(data.category || "Esenciales").trim().slice(0, 60) || "Esenciales",
    routineGroup: ROUTINE_LABELS[data.routineGroup] ? data.routineGroup : "DIARIO",
    packed: Boolean(data.packed),
    essential: Boolean(data.essential),
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };
  const ref = await addDoc(collection(state.db, "users", uid, "materials"), payload);
  return ref.id;
}

async function updateMaterialRecord(id, patch) {
  const allowed = {};
  if ("name" in patch) allowed.name = String(patch.name || "Material").trim().slice(0, 120);
  if ("category" in patch) allowed.category = String(patch.category || "Esenciales").trim().slice(0, 60) || "Esenciales";
  if ("routineGroup" in patch) allowed.routineGroup = ROUTINE_LABELS[patch.routineGroup] ? patch.routineGroup : "DIARIO";
  if ("packed" in patch) allowed.packed = Boolean(patch.packed);
  if ("essential" in patch) allowed.essential = Boolean(patch.essential);
  allowed.updatedAt = serverTimestamp();
  await updateDoc(doc(state.db, "users", state.user.uid, "materials", id), allowed);
}

async function deleteMaterialRecord(id) {
  await deleteDoc(doc(state.db, "users", state.user.uid, "materials", id));
}

async function resetAllMaterials() {
  const packed = state.materials.filter((m) => m.packed);
  if (!packed.length) {
    showSnack("Todos los materiales ya estaban sin marcar");
    return;
  }
  const batch = writeBatch(state.db);
  for (const m of packed) {
    batch.update(doc(state.db, "users", state.user.uid, "materials", m.id), {
      packed: false,
      updatedAt: serverTimestamp(),
    });
  }
  await batch.commit();
  showSnack("Lista diaria reiniciada");
}

async function seedStarterMaterials() {
  const batch = writeBatch(state.db);
  const colRef = collection(state.db, "users", state.user.uid, "materials");
  for (const item of STARTER_MATERIALS) {
    const newRef = doc(colRef);
    batch.set(newRef, {
      userId: state.user.uid,
      name: item.name,
      category: item.category,
      routineGroup: item.routineGroup,
      packed: false,
      essential: item.essential,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
  }
  await batch.commit();
  showSnack("Materiales esenciales cargados");
}

// ---------- Preferences ----------
async function savePreferences(next) {
  const uid = state.user.uid;
  const ref = doc(state.db, "users", uid, "preferences", "settings");
  const clean = {
    primaryCurrency: next.primaryCurrency === "USD" ? "USD" : "ARS",
    morningBriefEnabled: Boolean(next.morningBriefEnabled),
    morningBriefHour: Math.max(0, Math.min(23, Math.round(Number(next.morningBriefHour) || 0))),
    morningBriefMinute: Math.max(0, Math.min(59, Math.round(Number(next.morningBriefMinute) || 0))),
  };
  if (state.prefsExists) {
    await updateDoc(ref, { ...clean, updatedAt: serverTimestamp() });
  } else {
    await setDoc(ref, {
      userId: uid,
      ...clean,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
  }
  state.prefs = clean;
  updateTopBarStatus();
}

// ==================== APIs PÚBLICAS: DÓLAR Y CLIMA ====================
async function fetchDollarRates(showToast = false) {
  if (state.rates.loading) return;
  state.rates.loading = true;
  try {
    const res = await fetch("https://dolarapi.com/v1/dolares");
    if (!res.ok) throw new Error("No se pudo consultar la cotización");
    const list = await res.json();
    if (Array.isArray(list)) {
      for (const item of list) {
        const casa = String(item?.casa || "").toLowerCase();
        const venta = Number(item?.venta) || 0;
        if (venta <= 0) continue;
        if (casa === "oficial") state.rates.OFICIAL = venta;
        if (casa === "bolsa") state.rates.MEP = venta;
        if (casa === "blue") state.rates.BLUE = venta;
      }
      state.rates.updatedAt = Date.now();
    }
    if (showToast) showSnack("Cotizaciones actualizadas");
    renderHoy();
    renderGastos();
  } catch {
    if (showToast) showSnack("No se pudo actualizar el dólar ahora");
  } finally {
    state.rates.loading = false;
  }
}

function getSavedLocation() {
  try {
    const raw = localStorage.getItem(LOCATION_KEY);
    if (raw) {
      const parsed = JSON.parse(raw);
      if (Number.isFinite(parsed?.lat) && Number.isFinite(parsed?.lon)) {
        return { lat: parsed.lat, lon: parsed.lon, label: parsed.label || "Tu ubicación" };
      }
    }
  } catch {
    // ignore
  }
  return DEFAULT_COORDS;
}

function describeWeatherCode(code) {
  if (code === 0) return "Despejado";
  if (code <= 2) return "Parcialmente nublado";
  if (code === 3) return "Nublado";
  if (code >= 45 && code <= 48) return "Neblina";
  if (code >= 51 && code <= 57) return "Llovizna";
  if (code >= 61 && code <= 67) return "Lluvia";
  if (code >= 71 && code <= 77) return "Nieve";
  if (code >= 80 && code <= 82) return "Chaparrones";
  if (code >= 95) return "Tormenta";
  return "Variable";
}

function buildWeatherAdvice({ tempNow, tempMin, tempMax, rainProb, weatherCode }) {
  if (rainProb >= 45 || (weatherCode >= 51 && weatherCode <= 67) || (weatherCode >= 80 && weatherCode <= 99)) {
    return "Alta probabilidad de lluvia: sumá paraguas o piloto a tus materiales diarios.";
  }
  if ((tempMin !== null && tempMin <= 11) || (tempNow !== null && tempNow <= 13)) {
    return "Jornada fresca: llevá abrigo antes de salir.";
  }
  if ((tempMax !== null && tempMax >= 30) || (tempNow !== null && tempNow >= 29)) {
    return "Mucho calor: recordá botella de agua y protector solar.";
  }
  return "";
}

async function fetchWeather(coords = getSavedLocation(), showToast = false) {
  if (state.weather.loading) return;
  state.weather.loading = true;
  try {
    const url =
      `https://api.open-meteo.com/v1/forecast?latitude=${encodeURIComponent(coords.lat)}` +
      `&longitude=${encodeURIComponent(coords.lon)}` +
      `&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max` +
      `&forecast_days=1&timezone=auto`;
    const res = await fetch(url);
    if (!res.ok) throw new Error("Clima no disponible");
    const data = await res.json();
    const tempNow = data?.current?.temperature_2m;
    const weatherCode = Number(data?.current?.weather_code || 0);
    const tempMax = data?.daily?.temperature_2m_max?.[0] ?? null;
    const tempMin = data?.daily?.temperature_2m_min?.[0] ?? null;
    const rainProb = Number(data?.daily?.precipitation_probability_max?.[0] || 0);

    state.weather = {
      loaded: true,
      loading: false,
      locationLabel: coords.label || "Tu ubicación",
      tempNow: Number.isFinite(tempNow) ? Math.round(tempNow) : null,
      tempMin: Number.isFinite(tempMin) ? Math.round(tempMin) : null,
      tempMax: Number.isFinite(tempMax) ? Math.round(tempMax) : null,
      rainProb,
      weatherCode,
      description: describeWeatherCode(weatherCode),
      advice: buildWeatherAdvice({ tempNow, tempMin, tempMax, rainProb, weatherCode }),
    };
    if (showToast) showSnack(`Clima actualizado (${state.weather.locationLabel})`);
    renderHoy();
  } catch {
    state.weather.loading = false;
    if (showToast) showSnack("No se pudo obtener el clima ahora");
    renderHoy();
  }
}

function requestUserLocation() {
  if (!navigator.geolocation) {
    showSnack("Tu navegador no soporta geolocalización");
    return;
  }
  showSnack("Obteniendo tu ubicación...");
  navigator.geolocation.getCurrentPosition(
    (pos) => {
      const coords = {
        lat: Number(pos.coords.latitude.toFixed(4)),
        lon: Number(pos.coords.longitude.toFixed(4)),
        label: "Tu ubicación",
      };
      try {
        localStorage.setItem(LOCATION_KEY, JSON.stringify(coords));
      } catch {
        // ignore
      }
      fetchWeather(coords, true);
    },
    () => {
      showSnack("Permiso de ubicación denegado; usando Buenos Aires");
    },
    { enableHighAccuracy: false, timeout: 9000 }
  );
}

// ==================== GOOGLE CALENDAR & WORKSPACE SYNC ====================
async function refreshCalendarEvents(showToast = false) {
  if (!hasWorkspaceToken()) {
    renderHoy();
    renderAgenda();
    return;
  }
  state.workspace.loadingEvents = true;
  state.workspace.eventsError = "";
  renderHoy();
  renderAgenda();

  try {
    const start = new Date();
    start.setDate(start.getDate() - 3);
    start.setHours(0, 0, 0, 0);
    const end = new Date();
    end.setDate(end.getDate() + 15);
    end.setHours(23, 59, 59, 999);

    const events = await listCalendarEvents(
      state.workspace.token,
      start.toISOString(),
      end.toISOString()
    );
    state.workspace.events = events;
    state.workspace.lastSyncedAt = Date.now();
    if (showToast) showSnack(`Agenda sincronizada (${events.length} eventos)`);
  } catch (err) {
    state.workspace.eventsError = friendlyGoogleApiError(err, "Google Calendar");
    if (showToast) showSnack(state.workspace.eventsError, 4500);
  } finally {
    state.workspace.loadingEvents = false;
    updateTopBarStatus();
    renderHoy();
    renderAgenda();
  }
}

async function syncGoogleTasksFlow() {
  try {
    if (!hasScope(WORKSPACE_SCOPES.TASKS)) {
      await connectGoogleWorkspace([WORKSPACE_SCOPES.CALENDAR, WORKSPACE_SCOPES.TASKS, WORKSPACE_SCOPES.SHEETS]);
    }
    showSnack("Sincronizando con Google Tasks...");
    const remoteTasks = await listGoogleTasks(state.workspace.token);
    const localTitles = new Set(state.tasks.map((t) => (t.title || "").trim().toLowerCase()));
    const remoteTitles = new Set(remoteTasks.map((t) => (t.title || "").trim().toLowerCase()));

    let imported = 0;
    for (const rt of remoteTasks) {
      const cleanTitle = (rt.title || "").trim();
      if (!cleanTitle || localTitles.has(cleanTitle.toLowerCase())) continue;
      await createTaskRecord({
        title: cleanTitle,
        notes: (rt.notes || "").trim(),
        priority: "MEDIUM",
        dueAtMillis: rt.due ? Date.parse(rt.due) || 0 : 0,
        completed: false,
      });
      localTitles.add(cleanTitle.toLowerCase());
      imported += 1;
    }

    let exported = 0;
    const pendingLocal = state.tasks.filter((t) => !t.completed);
    for (const lt of pendingLocal) {
      const cleanTitle = (lt.title || "").trim();
      if (!cleanTitle || remoteTitles.has(cleanTitle.toLowerCase())) continue;
      await createGoogleTask(state.workspace.token, {
        title: cleanTitle,
        notes: lt.notes || "",
        dueAtMillis: lt.dueAtMillis || 0,
      });
      exported += 1;
    }

    showSnack(`Tasks listo: ${imported} importadas · ${exported} enviadas`, 4000);
  } catch (err) {
    showSnack(friendlyGoogleApiError(err, "Google Tasks"), 4500);
  }
}

async function exportSheetsFlow() {
  try {
    if (!hasScope(WORKSPACE_SCOPES.SHEETS)) {
      await connectGoogleWorkspace([WORKSPACE_SCOPES.CALENDAR, WORKSPACE_SCOPES.TASKS, WORKSPACE_SCOPES.SHEETS]);
    }
    showSnack("Creando hoja en Google Sheets...");
    const result = await exportToGoogleSheets(state.workspace.token, {
      expenses: state.expenses,
      tasks: state.tasks,
      usdToArsRate: getActiveRate(),
      rateLabel: RATE_LABELS[state.rateKind] || "MEP",
    });
    showSnack("Exportado a Google Sheets");
    openPcHubSheet(result.spreadsheetUrl);
  } catch (err) {
    showSnack(friendlyGoogleApiError(err, "Google Sheets"), 4500);
  }
}

function downloadCsvBackup() {
  const rate = getActiveRate();
  const lines = [
    ["Tipo", "Fecha", "Título", "Categoría/Prioridad", "Monto", "Moneda", "Equivalente ARS", "Estado/Notas"],
  ];
  for (const e of state.expenses) {
    const equiv = e.currency === "USD" ? (rate > 0 ? Math.round(e.amount * rate) : "") : Math.round(e.amount);
    lines.push([
      "Gasto",
      new Date(e.occurredAtMillis || Date.now()).toLocaleDateString("es-AR"),
      e.title || "",
      e.category || "OTROS",
      String(e.amount || 0),
      e.currency || "ARS",
      String(equiv),
      e.note || "",
    ]);
  }
  for (const t of state.tasks) {
    lines.push([
      "Tarea",
      t.dueAtMillis > 0 ? new Date(t.dueAtMillis).toLocaleDateString("es-AR") : "",
      t.title || "",
      t.priority || "MEDIUM",
      "",
      "",
      "",
      `${t.completed ? "Completada" : "Pendiente"}${t.notes ? " · " + t.notes : ""}`,
    ]);
  }
  const csv =
    "\uFEFF" +
    lines
      .map((row) =>
        row.map((cell) => `"${String(cell ?? "").replace(/"/g, '""')}"`).join(",")
      )
      .join("\r\n");

  const blob = new Blob([csv], { type: "text/csv;charset=utf-8;" });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = `pulso-respaldo-${dayKeyOf(new Date())}.csv`;
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  setTimeout(() => URL.revokeObjectURL(url), 1000);
  showSnack("Archivo CSV descargado");
}

// ==================== RESUMEN POR VOZ Y COMPARTIR ====================
function buildDailySummaryText() {
  const todayKey = dayKeyOf(new Date());
  const dateLabel = new Intl.DateTimeFormat("es-AR", {
    weekday: "long",
    day: "numeric",
    month: "long",
  }).format(new Date());

  const todayEvents = state.workspace.events.filter((e) => dayKeyOf(e.startEpochMillis) === todayKey);
  const pendingTasks = state.tasks.filter((t) => !t.completed);
  const { totalArs } = computeMonthlyExpenses();
  const readyMats = state.materials.filter((m) => m.packed).length;

  const parts = [`Resumen de Pulso para ${dateLabel}.`];
  if (state.weather.loaded && state.weather.tempNow !== null) {
    parts.push(
      `Clima en ${state.weather.locationLabel}: ${state.weather.tempNow} grados, ${state.weather.description}. Máxima ${state.weather.tempMax ?? "-"} y mínima ${state.weather.tempMin ?? "-"}.`
    );
    if (state.weather.advice) parts.push(state.weather.advice);
  }
  if (hasWorkspaceToken()) {
    if (todayEvents.length) {
      parts.push(
        `Tenés ${todayEvents.length} evento${todayEvents.length === 1 ? "" : "s"} hoy: ${todayEvents
          .slice(0, 3)
          .map((e) => `${e.summary}${e.allDay ? "" : " a las " + formatEventTime(e).split(" – ")[0]}`)
          .join(", ")}.`
      );
    } else {
      parts.push("No tenés eventos en Google Calendar para hoy.");
    }
  }
  parts.push(`Tenés ${pendingTasks.length} tarea${pendingTasks.length === 1 ? "" : "s"} pendiente${pendingTasks.length === 1 ? "" : "s"}.`);
  parts.push(`Gastos acumulados del mes: ${formatArs(totalArs)}.`);
  if (state.materials.length > 0) {
    parts.push(`Materiales diarios listos: ${readyMats} de ${state.materials.length}.`);
  }
  return parts.join(" ");
}

function toggleSpeakSummary() {
  if (!("speechSynthesis" in window)) {
    showSnack("Tu navegador no soporta lectura en voz alta");
    return;
  }
  if (state.speaking) {
    window.speechSynthesis.cancel();
    state.speaking = false;
    $("hoy-speak-label").textContent = "Escuchar mi día";
    return;
  }
  window.speechSynthesis.cancel();
  const utter = new SpeechSynthesisUtterance(buildDailySummaryText());
  utter.lang = "es-AR";
  const voices = window.speechSynthesis.getVoices();
  const esVoice = voices.find((v) => v.lang.toLowerCase().startsWith("es-ar")) || voices.find((v) => v.lang.toLowerCase().startsWith("es"));
  if (esVoice) utter.voice = esVoice;
  utter.onend = () => {
    state.speaking = false;
    $("hoy-speak-label").textContent = "Escuchar mi día";
  };
  utter.onerror = () => {
    state.speaking = false;
    $("hoy-speak-label").textContent = "Escuchar mi día";
  };
  state.speaking = true;
  $("hoy-speak-label").textContent = "Detener lectura";
  window.speechSynthesis.speak(utter);
}

async function shareDailySummary() {
  const text = buildDailySummaryText();
  if (navigator.share) {
    try {
      await navigator.share({ title: "Mi resumen en Pulso", text });
      return;
    } catch {
      // user cancelled or fallback
    }
  }
  try {
    await navigator.clipboard.writeText(text);
    showSnack("Resumen copiado al portapapeles");
  } catch {
    showSnack("No se pudo compartir el resumen");
  }
}

// ==================== CÁLCULOS ====================
function computeMonthlyExpenses() {
  const now = new Date();
  const rate = getActiveRate();
  let sumArsDirect = 0;
  let sumUsd = 0;
  const catTotals = {};

  for (const e of state.expenses) {
    if (!isSameMonth(e.occurredAtMillis, now)) continue;
    const amount = Number(e.amount) || 0;
    const arsVal = e.currency === "USD" ? (rate > 0 ? amount * rate : 0) : amount;
    if (e.currency === "USD") {
      sumUsd += amount;
    } else {
      sumArsDirect += amount;
    }
    const cat = e.category || "OTROS";
    catTotals[cat] = (catTotals[cat] || 0) + arsVal;
  }

  const usdInArs = rate > 0 ? sumUsd * rate : 0;
  const totalArs = sumArsDirect + usdInArs;
  return { sumArsDirect, sumUsd, usdInArs, totalArs, catTotals, rate };
}

// ==================== NAVEGACIÓN Y TOP BAR ====================
function updateTopBarStatus() {
  if (!state.user) return;
  const name = state.user.displayName || state.user.email || "P";
  $("user-avatar-initial").textContent = name.trim().charAt(0).toUpperCase() || "P";

  const statusEl = $("top-sync-status");
  if (hasWorkspaceToken()) {
    statusEl.textContent = "Cloud + Calendar activos";
    statusEl.classList.add("calendar-on");
  } else {
    statusEl.textContent = "Cloud Sync activo";
    statusEl.classList.remove("calendar-on");
  }

  const chip = $("top-currency-chip");
  chip.textContent = state.prefs.primaryCurrency || "ARS";
  chip.classList.remove("hidden");
}

function switchTab(tab, opts = {}) {
  state.tab = tab;
  if (opts.tareasSubtab) state.tareasSubtab = opts.tareasSubtab;

  document.querySelectorAll(".tab-panel").forEach((panel) => {
    panel.classList.toggle("active", panel.id === `tab-${tab}`);
  });
  document.querySelectorAll(".nav-item, .rail-item").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.tab === tab);
  });

  const fab = $("main-fab");
  if (tab === "hoy") {
    fab.classList.add("hidden");
  } else {
    fab.classList.remove("hidden");
    fab.classList.toggle("sky", tab === "agenda");
    fab.setAttribute(
      "aria-label",
      tab === "agenda"
        ? "Nuevo evento en Calendar"
        : tab === "gastos"
        ? "Agregar gasto"
        : state.tareasSubtab === "materiales"
        ? "Agregar material"
        : "Agregar tarea"
    );
  }

  renderAll();
}

// ==================== RENDERERS ====================
function renderAll() {
  if (!state.user) return;
  updateTopBarStatus();
  renderHoy();
  renderAgenda();
  renderGastos();
  renderTareasMateriales();
}

function renderHoy() {
  // Fecha
  const dateStr = new Intl.DateTimeFormat("es-AR", {
    weekday: "long",
    day: "numeric",
    month: "long",
  }).format(new Date());
  $("hoy-date-label").textContent = capitalize(dateStr);

  // Clima
  if (state.weather.loaded && state.weather.tempNow !== null) {
    $("hoy-weather-title").textContent = `${state.weather.tempNow}°C · ${state.weather.description}`;
    const rainText = state.weather.rainProb > 0 ? ` · Lluvia ${state.weather.rainProb}%` : "";
    $("hoy-weather-sub").textContent = `${state.weather.locationLabel} · Máx ${state.weather.tempMax ?? "-"}° / Mín ${state.weather.tempMin ?? "-"}°${rainText}`;
  } else if (state.weather.loading) {
    $("hoy-weather-title").textContent = "Clima y asistente diario";
    $("hoy-weather-sub").textContent = "Consultando pronóstico en vivo...";
  } else {
    $("hoy-weather-title").textContent = "Clima y asistente diario";
    $("hoy-weather-sub").textContent = "Tocá Ubicación para ver tu pronóstico local.";
  }

  const adviceEl = $("hoy-weather-advice");
  if (state.weather.advice) {
    adviceEl.textContent = `Tip: ${state.weather.advice}`;
    adviceEl.classList.remove("hidden");
  } else {
    adviceEl.classList.add("hidden");
  }

  // Tile Gastos del mes
  const { totalArs, sumUsd, rate } = computeMonthlyExpenses();
  $("hoy-month-total").textContent = formatArs(totalArs);
  if (sumUsd > 0 && rate > 0) {
    $("hoy-month-sub").textContent = `Incluye ${formatUsd(sumUsd)} (${RATE_LABELS[state.rateKind]})`;
  } else if (sumUsd > 0) {
    $("hoy-month-sub").textContent = `+ ${formatUsd(sumUsd)} (sin cotización)`;
  } else {
    $("hoy-month-sub").textContent = "En pesos (ARS)";
  }

  // Tile Materiales + SVG Ring
  const totalMats = state.materials.length;
  const readyMats = state.materials.filter((m) => m.packed).length;
  const ratio = totalMats > 0 ? readyMats / totalMats : 0;
  $("hoy-ring-fill").setAttribute("stroke-dashoffset", String(RING_CIRCUMFERENCE * (1 - ratio)));
  $("hoy-ring-pct").textContent = `${Math.round(ratio * 100)}%`;
  $("hoy-mats-count").textContent = `${readyMats}/${totalMats}`;

  // Agenda de hoy
  const calBox = $("hoy-calendar-content");
  clear(calBox);
  if (!hasWorkspaceToken()) {
    calBox.appendChild(
      el(
        "div",
        { class: "empty-box", style: { padding: "16px 14px" } },
        el("p", { style: { marginBottom: "10px", fontSize: "0.84rem" }, text: "Conectá Google Calendar para ver y crear tus eventos del día acá mismo." }),
        el(
          "button",
          {
            type: "button",
            class: "btn-sky",
            onClick: () =>
              connectGoogleWorkspace([WORKSPACE_SCOPES.CALENDAR, WORKSPACE_SCOPES.TASKS, WORKSPACE_SCOPES.SHEETS]).catch((err) =>
                showSnack(mapFirebaseError(err), 4000)
              ),
          },
          "Conectar Google Calendar"
        )
      )
    );
  } else if (state.workspace.loadingEvents && !state.workspace.events.length) {
    calBox.appendChild(el("div", { class: "empty-box", text: "Cargando tus eventos de hoy..." }));
  } else if (state.workspace.eventsError) {
    calBox.appendChild(
      el(
        "div",
        { class: "error-box", style: { marginBottom: "0" } },
        state.workspace.eventsError
      )
    );
  } else {
    const todayKey = dayKeyOf(new Date());
    const todayEvents = state.workspace.events.filter((ev) => dayKeyOf(ev.startEpochMillis) === todayKey);
    if (!todayEvents.length) {
      calBox.appendChild(el("div", { class: "empty-box", style: { padding: "14px" }, text: "No tenés eventos agendados para hoy." }));
    } else {
      const stack = el("div", { class: "list-stack" });
      for (const ev of todayEvents.slice(0, 4)) {
        stack.appendChild(buildEventCard(ev));
      }
      calBox.appendChild(stack);
    }
  }

  // Tareas pendientes (top 4)
  const taskBox = $("hoy-tasks-list");
  clear(taskBox);
  const pending = state.tasks.filter((t) => !t.completed);
  if (!pending.length) {
    taskBox.appendChild(
      el("div", { class: "empty-box", style: { padding: "14px" }, text: "Todo al día. No hay tareas pendientes." })
    );
  } else {
    for (const t of pending.slice(0, 4)) {
      taskBox.appendChild(buildTaskCard(t));
    }
  }
}

function renderAgenda() {
  const selectedDate = parseDayKey(state.selectedDayKey);
  const monthStr = new Intl.DateTimeFormat("es-AR", { month: "long", year: "numeric" }).format(selectedDate);
  $("agenda-month-label").textContent = capitalize(monthStr);

  const connected = hasWorkspaceToken();
  $("agenda-refresh-btn").classList.toggle("hidden", !connected);

  // Day strip (-3 a +14 días)
  const strip = $("agenda-day-strip");
  clear(strip);
  const today = new Date();
  const todayKey = dayKeyOf(today);
  const dowFmt = new Intl.DateTimeFormat("es-AR", { weekday: "short" });

  for (let offset = -3; offset <= 14; offset += 1) {
    const d = new Date(today.getFullYear(), today.getMonth(), today.getDate() + offset);
    const key = dayKeyOf(d);
    const hasEvent = state.workspace.events.some((ev) => dayKeyOf(ev.startEpochMillis) === key);
    const hasTask = state.tasks.some((t) => !t.completed && t.dueAtMillis > 0 && dayKeyOf(t.dueAtMillis) === key);
    const btn = el(
      "button",
      {
        type: "button",
        class: `day-chip${key === state.selectedDayKey ? " selected" : ""}${key === todayKey ? " today" : ""}`,
        onClick: () => {
          state.selectedDayKey = key;
          renderAgenda();
        },
      },
      el("span", { class: "day-chip-dow", text: dowFmt.format(d).replace(".", "") }),
      el("span", { class: "day-chip-num", text: String(d.getDate()) }),
      hasEvent || hasTask ? el("span", { class: "day-chip-dot", "aria-hidden": "true" }) : null
    );
    strip.appendChild(btn);
  }

  // Banner conexión Calendar
  const banner = $("agenda-calendar-banner");
  clear(banner);
  if (!connected) {
    banner.appendChild(
      el(
        "div",
        { class: "card-elevated" },
        el(
          "div",
          { class: "row-between", style: { flexWrap: "wrap", gap: "10px" } },
          el(
            "div",
            { style: { flex: "1 1 200px" } },
            el("div", { style: { fontWeight: "700", fontSize: "0.94rem", color: "var(--sky)" }, text: "Conectar Google Calendar" }),
            el("div", {
              style: { fontSize: "0.78rem", color: "var(--text-secondary)", marginTop: "2px" },
              text: "Mirá, creá, editá y borrá eventos sincronizados con Android e iPhone.",
            })
          ),
          el(
            "button",
            {
              type: "button",
              class: "btn-sky",
              onClick: () =>
                connectGoogleWorkspace([WORKSPACE_SCOPES.CALENDAR, WORKSPACE_SCOPES.TASKS, WORKSPACE_SCOPES.SHEETS]).catch((err) =>
                  showSnack(mapFirebaseError(err), 4000)
                ),
            },
            "Conectar"
          )
        )
      )
    );
  } else if (state.workspace.eventsError) {
    banner.appendChild(
      el(
        "div",
        { class: "error-box", style: { marginBottom: "0" } },
        state.workspace.eventsError
      )
    );
  } else if (state.workspace.lastSyncedAt) {
    banner.appendChild(
      el(
        "div",
        { class: "row-between", style: { padding: "0 4px" } },
        el("span", {
          style: { fontSize: "0.74rem", color: "var(--sky)", fontWeight: "600" },
          text: `Sincronizado ${new Intl.DateTimeFormat("es-AR", { hour: "2-digit", minute: "2-digit" }).format(new Date(state.workspace.lastSyncedAt))}`,
        }),
        el(
          "button",
          {
            type: "button",
            class: "btn-outlined",
            style: { minHeight: "36px", padding: "4px 10px", fontSize: "0.75rem" },
            onClick: disconnectGoogleWorkspace,
          },
          "Desconectar"
        )
      )
    );
  }

  // Lista de eventos del día seleccionado
  const eventsList = $("agenda-events-list");
  clear(eventsList);
  const dayEvents = state.workspace.events.filter((ev) => dayKeyOf(ev.startEpochMillis) === state.selectedDayKey);
  if (connected && state.workspace.loadingEvents && !state.workspace.events.length) {
    eventsList.appendChild(el("div", { class: "empty-box", text: "Sincronizando eventos..." }));
  } else if (connected && !dayEvents.length) {
    eventsList.appendChild(
      el(
        "div",
        { class: "empty-box" },
        el("div", { text: "No hay eventos para este día." }),
        el(
          "button",
          {
            type: "button",
            class: "btn-sky",
            style: { marginTop: "10px" },
            onClick: () => openEventSheet(null),
          },
          "+ Crear evento"
        )
      )
    );
  } else if (dayEvents.length) {
    for (const ev of dayEvents) eventsList.appendChild(buildEventCard(ev));
  }

  // Tareas con vencimiento en este día
  const dayTasks = state.tasks.filter(
    (t) => t.dueAtMillis > 0 && dayKeyOf(t.dueAtMillis) === state.selectedDayKey
  );
  const tasksSection = $("agenda-tasks-section");
  const tasksList = $("agenda-tasks-list");
  clear(tasksList);
  if (dayTasks.length) {
    tasksSection.classList.remove("hidden");
    for (const t of dayTasks) tasksList.appendChild(buildTaskCard(t));
  } else {
    tasksSection.classList.add("hidden");
  }
}

function renderGastos() {
  const { sumArsDirect, sumUsd, usdInArs, totalArs, catTotals, rate } = computeMonthlyExpenses();
  const rateName = RATE_LABELS[state.rateKind] || "MEP";
  $("gastos-rate-badge").textContent = rate > 0 ? `${rateName} · $${Math.round(rate).toLocaleString("es-AR")}` : rateName;
  $("gastos-total-ars").textContent = formatArs(totalArs);

  const parts = [];
  if (sumArsDirect > 0) parts.push(`${formatArs(sumArsDirect)} ARS`);
  if (sumUsd > 0) {
    parts.push(
      rate > 0 ? `${formatUsd(sumUsd)} (≈ ${formatArs(usdInArs)})` : `${formatUsd(sumUsd)}`
    );
  }
  $("gastos-breakdown").textContent = parts.length ? parts.join(" · ") : "Sin gastos registrados este mes";

  // Active chips
  document.querySelectorAll("#gastos-rate-row .chip").forEach((c) => {
    c.classList.toggle("active", c.dataset.rateKind === state.rateKind);
  });
  document.querySelectorAll("#gastos-filter-row .chip").forEach((c) => {
    c.classList.toggle("active", c.dataset.expFilter === state.expenseFilter);
  });

  // Desglose por categoría
  const catCard = $("gastos-cat-card");
  const catBars = $("gastos-cat-bars");
  clear(catBars);
  const sortedCats = Object.entries(catTotals)
    .filter(([, v]) => v > 0)
    .sort((a, b) => b[1] - a[1]);

  if (sortedCats.length && totalArs > 0) {
    catCard.classList.remove("hidden");
    for (const [key, val] of sortedCats) {
      const meta = getCategoryMeta(key);
      const pct = Math.min(100, Math.round((val / totalArs) * 100));
      catBars.appendChild(
        el(
          "div",
          {},
          el(
            "div",
            { class: "row-between", style: { fontSize: "0.82rem" } },
            el("span", { style: { fontWeight: "600" }, text: `${meta.label} (${pct}%)` }),
            el("span", { style: { color: "var(--text-secondary)" }, text: formatArs(val) })
          ),
          el(
            "div",
            { class: "cat-bar-track" },
            el("div", { class: "cat-bar-fill", style: { width: `${pct}%`, background: meta.color } })
          )
        )
      );
    }
  } else {
    catCard.classList.add("hidden");
  }

  // Lista de gastos
  const list = $("gastos-list");
  clear(list);
  const filtered = state.expenses.filter((e) =>
    state.expenseFilter === "ALL" ? true : e.currency === state.expenseFilter
  );
  if (!filtered.length) {
    list.appendChild(el("div", { class: "empty-box", text: "Todavía no cargaste gastos en este filtro." }));
    return;
  }

  for (const e of filtered) {
    const meta = getCategoryMeta(e.category);
    const equivArs = e.currency === "USD" && rate > 0 ? formatArs(e.amount * rate) : "";
    list.appendChild(
      el(
        "div",
        { class: "item-card" },
        el(
          "div",
          {
            class: "item-main",
            onClick: () => openExpenseSheet(e),
          },
          el("div", { class: "item-title", text: e.title || "Gasto" }),
          el(
            "div",
            { class: "item-meta" },
            el("span", { class: "badge badge-slate", style: { color: meta.color }, text: meta.label }),
            el("span", { text: formatShortDate(e.occurredAtMillis) }),
            e.note ? el("span", { text: `· ${e.note.slice(0, 40)}${e.note.length > 40 ? "…" : ""}` }) : null
          )
        ),
        el(
          "div",
          { class: "item-right", style: { cursor: "pointer" }, onClick: () => openExpenseSheet(e) },
          el("div", { class: "item-amount", text: formatMoney(e.amount, e.currency) }),
          equivArs ? el("div", { class: "item-equiv", text: `≈ ${equivArs}` }) : null
        )
      )
    );
  }
}

function renderTareasMateriales() {
  const isMats = state.tareasSubtab === "materiales";
  $("tareas-heading").textContent = isMats ? "Materiales diarios" : "Tareas pendientes";
  $("seg-tareas-btn").classList.toggle("active", !isMats);
  $("seg-tareas-btn").setAttribute("aria-selected", String(!isMats));
  $("seg-materiales-btn").classList.toggle("active", isMats);
  $("seg-materiales-btn").setAttribute("aria-selected", String(isMats));
  $("subpanel-tareas").classList.toggle("hidden", isMats);
  $("subpanel-tareas").style.display = isMats ? "none" : "flex";
  $("subpanel-materiales").classList.toggle("hidden", !isMats);
  $("subpanel-materiales").style.display = isMats ? "flex" : "none";

  // Subpanel Tareas
  const pendingList = $("tareas-pending-list");
  const doneSection = $("tareas-done-section");
  const doneList = $("tareas-done-list");
  clear(pendingList);
  clear(doneList);

  const pending = state.tasks.filter((t) => !t.completed);
  const done = state.tasks.filter((t) => t.completed);

  if (!pending.length) {
    pendingList.appendChild(el("div", { class: "empty-box", text: "No tenés tareas pendientes." }));
  } else {
    for (const t of pending) pendingList.appendChild(buildTaskCard(t));
  }

  if (done.length) {
    doneSection.classList.remove("hidden");
    for (const t of done) doneList.appendChild(buildTaskCard(t));
  } else {
    doneSection.classList.add("hidden");
  }

  // Subpanel Materiales
  document.querySelectorAll("#materiales-filter-row .chip").forEach((c) => {
    c.classList.toggle("active", c.dataset.matFilter === state.materialFilter);
  });
  $("materiales-seed-btn").classList.toggle("hidden", state.materials.length > 0);

  const matList = $("materiales-list");
  clear(matList);
  const filteredMats = state.materials.filter((m) =>
    state.materialFilter === "ALL" ? true : m.routineGroup === state.materialFilter
  );

  if (!filteredMats.length) {
    matList.appendChild(
      el("div", {
        class: "empty-box",
        text: state.materials.length
          ? "No hay materiales en este filtro."
          : "Tu lista está vacía. Tocá 'Cargar esenciales' o agregá uno con +.",
      })
    );
  } else {
    for (const m of filteredMats) {
      matList.appendChild(buildMaterialCard(m));
    }
  }
}

function buildEventCard(ev) {
  return el(
    "div",
    { class: "item-card event-card" },
    el(
      "div",
      { class: "item-main", onClick: () => openEventSheet(ev) },
      el("div", { class: "item-title", text: ev.summary || "(Sin título)" }),
      el(
        "div",
        { class: "item-meta" },
        el("span", { class: "badge badge-sky", text: formatEventTime(ev) }),
        ev.location
          ? el(
              "a",
              {
                href: `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(ev.location)}`,
                target: "_blank",
                rel: "noopener noreferrer",
                onClick: (e) => e.stopPropagation(),
                text: `📍 ${ev.location}`,
              }
            )
          : null
      )
    ),
    el(
      "button",
      {
        type: "button",
        class: "icon-btn sky",
        "aria-label": "Editar evento",
        onClick: () => openEventSheet(ev),
      },
      svgIcon([["path", { d: "M12 20h9" }], ["path", { d: "M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4Z" }]], 18)
    )
  );
}

function buildTaskCard(t) {
  const prio = PRIORITY_META[t.priority] || PRIORITY_META.MEDIUM;
  return el(
    "div",
    { class: "item-card" },
    el(
      "button",
      {
        type: "button",
        class: `check-btn${t.completed ? " checked" : ""}`,
        "aria-label": t.completed ? "Marcar pendiente" : "Marcar completada",
        onClick: () => updateTaskRecord(t.id, { completed: !t.completed }).catch((err) => showSnack(mapFirebaseError(err))),
      },
      el("span", { class: "check-circle", text: t.completed ? "✓" : "" })
    ),
    el(
      "div",
      { class: "item-main", onClick: () => openTaskSheet(t) },
      el("div", { class: `item-title${t.completed ? " done" : ""}`, text: t.title || "Tarea" }),
      el(
        "div",
        { class: "item-meta" },
        el("span", { class: `badge ${prio.cls}`, text: prio.label }),
        t.dueAtMillis > 0 ? el("span", { text: formatShortDate(t.dueAtMillis) }) : null,
        t.notes ? el("span", { text: `· ${t.notes.slice(0, 36)}${t.notes.length > 36 ? "…" : ""}` }) : null
      )
    )
  );
}

function buildMaterialCard(m) {
  return el(
    "div",
    { class: "item-card" },
    el(
      "button",
      {
        type: "button",
        class: `check-btn${m.packed ? " checked" : ""}`,
        "aria-label": m.packed ? "Desmarcar material" : "Marcar listo",
        onClick: () => updateMaterialRecord(m.id, { packed: !m.packed }).catch((err) => showSnack(mapFirebaseError(err))),
      },
      el("span", { class: "check-circle", text: m.packed ? "✓" : "" })
    ),
    el(
      "div",
      { class: "item-main", onClick: () => openMaterialSheet(m) },
      el("div", { class: `item-title${m.packed ? " done" : ""}`, text: m.name || "Material" }),
      el(
        "div",
        { class: "item-meta" },
        el("span", { class: "badge badge-slate", text: ROUTINE_LABELS[m.routineGroup] || "Diario" }),
        m.essential ? el("span", { class: "badge badge-amber", text: "Esencial" }) : null,
        m.category ? el("span", { text: m.category }) : null
      )
    )
  );
}

// ==================== SHEETS / MODALES ====================
function openSheet(titleText, contentNodes) {
  const body = $("sheet-body");
  clear(body);
  body.appendChild(el("h2", { class: "sheet-title", text: titleText }));
  for (const node of contentNodes) {
    if (node) body.appendChild(node);
  }
  $("sheet-backdrop").classList.remove("hidden");
}

function closeSheet() {
  $("sheet-backdrop").classList.add("hidden");
  clear($("sheet-body"));
}

function makeField(labelText, inputNode) {
  return el("div", { class: "field" }, el("label", { text: labelText }), inputNode);
}

function openExpenseSheet(expense = null) {
  const titleIn = el("input", { type: "text", required: true, maxlength: "120", value: expense?.title || "", placeholder: "Ej: Almuerzo, Uber, Supermercado" });
  const amountIn = el("input", { type: "number", step: "0.01", min: "0.01", required: true, value: expense ? String(expense.amount) : "", placeholder: "0" });
  const currencyIn = el(
    "select",
    {},
    el("option", { value: "ARS", selected: (expense?.currency || state.prefs.primaryCurrency) === "ARS" }, "ARS ($)"),
    el("option", { value: "USD", selected: (expense?.currency || state.prefs.primaryCurrency) === "USD" }, "USD (US$)")
  );
  const categoryIn = el(
    "select",
    {},
    ...EXPENSE_CATEGORIES.map((c) => el("option", { value: c.key, selected: (expense?.category || "COMIDA") === c.key }, c.label))
  );
  const dateIn = el("input", { type: "date", value: dayKeyOf(expense?.occurredAtMillis ? new Date(expense.occurredAtMillis) : new Date()) });
  const noteIn = el("textarea", { maxlength: "300", placeholder: "Nota opcional" }, expense?.note || "");

  const form = el(
    "form",
    {
      onSubmit: async (e) => {
        e.preventDefault();
        const dateObj = dateIn.value ? parseDayKey(dateIn.value) : new Date();
        dateObj.setHours(12, 0, 0, 0);
        const data = {
          title: titleIn.value,
          amount: Number(amountIn.value),
          currency: currencyIn.value,
          category: categoryIn.value,
          occurredAtMillis: dateObj.getTime(),
          note: noteIn.value,
        };
        try {
          if (expense) {
            await updateExpenseRecord(expense.id, data);
            showSnack("Gasto actualizado");
          } else {
            const id = await createExpenseRecord(data);
            setUndo({ kind: "expense", id, label: `Gasto "${data.title}" guardado` });
          }
          closeSheet();
        } catch (err) {
          showSnack(mapFirebaseError(err), 4000);
        }
      },
    },
    makeField("Concepto", titleIn),
    el("div", { class: "field-row" }, makeField("Monto", amountIn), makeField("Moneda", currencyIn)),
    el("div", { class: "field-row" }, makeField("Categoría", categoryIn), makeField("Fecha", dateIn)),
    makeField("Nota", noteIn),
    el(
      "div",
      { class: "sheet-actions" },
      expense
        ? el(
            "button",
            {
              type: "button",
              class: "btn-danger",
              onClick: async () => {
                await deleteExpenseRecord(expense.id);
                closeSheet();
                showSnack("Gasto eliminado");
              },
            },
            "Eliminar"
          )
        : null,
      el("button", { type: "button", class: "btn-outlined", onClick: closeSheet }, "Cancelar"),
      el("button", { type: "submit", class: "btn-primary" }, expense ? "Guardar cambios" : "Agregar gasto")
    )
  );

  openSheet(expense ? "Editar gasto" : "Nuevo gasto", [form]);
}

function openTaskSheet(task = null) {
  const titleIn = el("input", { type: "text", required: true, maxlength: "160", value: task?.title || "", placeholder: "Ej: Comprar café, enviar TP..." });
  const prioIn = el(
    "select",
    {},
    el("option", { value: "HIGH", selected: task?.priority === "HIGH" }, "Alta"),
    el("option", { value: "MEDIUM", selected: !task || task?.priority === "MEDIUM" }, "Media"),
    el("option", { value: "LOW", selected: task?.priority === "LOW" }, "Baja")
  );
  const dueIn = el("input", { type: "date", value: toDateInputValue(task?.dueAtMillis || 0) });
  const notesIn = el("textarea", { maxlength: "500", placeholder: "Detalles opcionales" }, task?.notes || "");

  const form = el(
    "form",
    {
      onSubmit: async (e) => {
        e.preventDefault();
        let dueAtMillis = 0;
        if (dueIn.value) {
          const d = parseDayKey(dueIn.value);
          d.setHours(10, 0, 0, 0);
          dueAtMillis = d.getTime();
        }
        const data = {
          title: titleIn.value,
          priority: prioIn.value,
          dueAtMillis,
          notes: notesIn.value,
        };
        try {
          if (task) {
            await updateTaskRecord(task.id, data);
            showSnack("Tarea actualizada");
          } else {
            const id = await createTaskRecord(data);
            setUndo({ kind: "task", id, label: `Tarea "${data.title}" agregada` });
          }
          closeSheet();
        } catch (err) {
          showSnack(mapFirebaseError(err), 4000);
        }
      },
    },
    makeField("Título", titleIn),
    el("div", { class: "field-row" }, makeField("Prioridad", prioIn), makeField("Fecha límite", dueIn)),
    makeField("Notas", notesIn),
    el(
      "div",
      { class: "sheet-actions" },
      task
        ? el(
            "button",
            {
              type: "button",
              class: "btn-danger",
              onClick: async () => {
                await deleteTaskRecord(task.id);
                closeSheet();
                showSnack("Tarea eliminada");
              },
            },
            "Eliminar"
          )
        : null,
      el("button", { type: "button", class: "btn-outlined", onClick: closeSheet }, "Cancelar"),
      el("button", { type: "submit", class: "btn-primary" }, task ? "Guardar cambios" : "Agregar tarea")
    )
  );

  openSheet(task ? "Editar tarea" : "Nueva tarea", [form]);
}

function openMaterialSheet(mat = null) {
  const nameIn = el("input", { type: "text", required: true, maxlength: "120", value: mat?.name || "", placeholder: "Ej: Llaves, Cargador..." });
  const catIn = el("input", { type: "text", maxlength: "60", value: mat?.category || "Esenciales", placeholder: "Esenciales, Tecnología..." });
  const groupIn = el(
    "select",
    {},
    el("option", { value: "DIARIO", selected: !mat || mat?.routineGroup === "DIARIO" }, "Diario"),
    el("option", { value: "TRABAJO", selected: mat?.routineGroup === "TRABAJO" }, "Trabajo"),
    el("option", { value: "SALIDA", selected: mat?.routineGroup === "SALIDA" }, "Salida")
  );
  const essentialIn = el("input", { type: "checkbox", checked: Boolean(mat?.essential) });

  const form = el(
    "form",
    {
      onSubmit: async (e) => {
        e.preventDefault();
        const data = {
          name: nameIn.value,
          category: catIn.value || "Esenciales",
          routineGroup: groupIn.value,
          essential: essentialIn.checked,
        };
        try {
          if (mat) {
            await updateMaterialRecord(mat.id, data);
            showSnack("Material actualizado");
          } else {
            const id = await createMaterialRecord(data);
            setUndo({ kind: "material", id, label: `Material "${data.name}" guardado` });
          }
          closeSheet();
        } catch (err) {
          showSnack(mapFirebaseError(err), 4000);
        }
      },
    },
    makeField("Nombre", nameIn),
    el("div", { class: "field-row" }, makeField("Categoría", catIn), makeField("Rutina", groupIn)),
    el("label", { class: "toggle-line", style: { marginBottom: "12px" } }, el("span", { text: "Marcar como esencial" }), essentialIn),
    el(
      "div",
      { class: "sheet-actions" },
      mat
        ? el(
            "button",
            {
              type: "button",
              class: "btn-danger",
              onClick: async () => {
                await deleteMaterialRecord(mat.id);
                closeSheet();
                showSnack("Material eliminado");
              },
            },
            "Eliminar"
          )
        : null,
      el("button", { type: "button", class: "btn-outlined", onClick: closeSheet }, "Cancelar"),
      el("button", { type: "submit", class: "btn-primary" }, mat ? "Guardar cambios" : "Agregar material")
    )
  );

  openSheet(mat ? "Editar material" : "Nuevo material", [form]);
}

function openEventSheet(ev = null, prefill = null) {
  if (!hasWorkspaceToken()) {
    openSheet("Conectar Google Calendar", [
      el("p", {
        style: { fontSize: "0.9rem", color: "var(--text-secondary)", marginBottom: "16px", lineHeight: "1.48" },
        text: "Para crear o editar eventos directamente en tu Google Calendar, conectá tu cuenta de Google en un toque.",
      }),
      el(
        "div",
        { class: "sheet-actions" },
        el("button", { type: "button", class: "btn-outlined", onClick: closeSheet }, "Cancelar"),
        el(
          "button",
          {
            type: "button",
            class: "btn-sky",
            onClick: async () => {
              try {
                await connectGoogleWorkspace([WORKSPACE_SCOPES.CALENDAR, WORKSPACE_SCOPES.TASKS, WORKSPACE_SCOPES.SHEETS]);
                openEventSheet(ev, prefill);
              } catch (err) {
                showSnack(mapFirebaseError(err), 4000);
              }
            },
          },
          "Conectar Google Calendar"
        )
      ),
    ]);
    return;
  }

  const baseStart = ev?.startEpochMillis || prefill?.startEpochMillis || (() => {
    const d = parseDayKey(state.selectedDayKey);
    d.setHours(10, 0, 0, 0);
    return d.getTime();
  })();
  const baseEnd = ev?.endEpochMillis || prefill?.endEpochMillis || baseStart + 3_600_000;

  const summaryIn = el("input", { type: "text", required: true, value: ev?.summary || prefill?.summary || "", placeholder: "Ej: Reunión con equipo" });
  const startIn = el("input", { type: "datetime-local", required: true, value: toDatetimeLocalValue(baseStart) });
  const endIn = el("input", { type: "datetime-local", required: true, value: toDatetimeLocalValue(baseEnd) });
  const locationIn = el("input", { type: "text", value: ev?.location || prefill?.location || "", placeholder: "Lugar o enlace (opcional)" });
  const descIn = el("textarea", { placeholder: "Descripción (opcional)" }, ev?.description || prefill?.description || "");

  const form = el(
    "form",
    {
      onSubmit: async (e) => {
        e.preventDefault();
        const startMs = Date.parse(startIn.value);
        let endMs = Date.parse(endIn.value);
        if (!Number.isFinite(startMs)) {
          showSnack("Fecha de inicio inválida");
          return;
        }
        if (!Number.isFinite(endMs) || endMs <= startMs) endMs = startMs + 3_600_000;
        const payload = {
          summary: summaryIn.value,
          location: locationIn.value,
          description: descIn.value,
          startEpochMillis: startMs,
          endEpochMillis: endMs,
        };
        try {
          if (ev?.id) {
            await updateCalendarEvent(state.workspace.token, ev.id, payload);
            showSnack("Evento actualizado en Google Calendar");
          } else {
            const created = await createCalendarEvent(state.workspace.token, payload);
            setUndo({ kind: "event", id: created?.id || "", label: `Evento "${payload.summary}" agendado` });
          }
          closeSheet();
          await refreshCalendarEvents();
        } catch (err) {
          showSnack(friendlyGoogleApiError(err, "Google Calendar"), 4500);
        }
      },
    },
    makeField("Título", summaryIn),
    el("div", { class: "field-row" }, makeField("Inicio", startIn), makeField("Fin", endIn)),
    makeField("Ubicación", locationIn),
    makeField("Descripción", descIn),
    el(
      "div",
      { class: "sheet-actions" },
      ev?.id
        ? el(
            "button",
            {
              type: "button",
              class: "btn-danger",
              onClick: async () => {
                try {
                  await deleteCalendarEvent(state.workspace.token, ev.id);
                  closeSheet();
                  showSnack("Evento eliminado de Google Calendar");
                  await refreshCalendarEvents();
                } catch (err) {
                  showSnack(friendlyGoogleApiError(err, "Google Calendar"), 4500);
                }
              },
            },
            "Eliminar"
          )
        : null,
      el("button", { type: "button", class: "btn-outlined", onClick: closeSheet }, "Cancelar"),
      el("button", { type: "submit", class: "btn-sky" }, ev ? "Guardar cambios" : "Agendar evento")
    )
  );

  openSheet(ev ? "Editar evento" : "Nuevo evento (Calendar)", [
    ev?.htmlLink
      ? el(
          "a",
          {
            href: ev.htmlLink,
            target: "_blank",
            rel: "noopener noreferrer",
            style: { display: "inline-block", fontSize: "0.8rem", marginBottom: "12px" },
          },
          "Abrir en Google Calendar Web →"
        )
      : null,
    form,
  ]);
}

function openPcHubSheet(latestSheetUrl = "") {
  const sheetUrl = latestSheetUrl || getSavedSheetUrl();
  const calOk = hasScope(WORKSPACE_SCOPES.CALENDAR);
  const tasksOk = hasScope(WORKSPACE_SCOPES.TASKS);
  const sheetsOk = hasScope(WORKSPACE_SCOPES.SHEETS);

  const statusRow = (label, ok, desc) =>
    el(
      "div",
      { class: "card-elevated", style: { marginBottom: "10px" } },
      el(
        "div",
        { class: "row-between" },
        el("strong", { style: { fontSize: "0.9rem" }, text: label }),
        el("span", { class: `badge ${ok ? "badge-emerald" : "badge-slate"}`, text: ok ? "Conectado" : "Pendiente" })
      ),
      el("div", { style: { fontSize: "0.78rem", color: "var(--text-secondary)", marginTop: "3px" }, text: desc })
    );

  openSheet("Hub PC · Google Workspace", [
    el("p", {
      style: { fontSize: "0.84rem", color: "var(--text-secondary)", marginBottom: "14px", lineHeight: "1.45" },
      text: "Conectá tu cuenta una sola vez para sincronizar Calendar, Google Tasks y exportar gastos a Google Sheets.",
    }),
    statusRow("Google Calendar", calOk, "Lectura y edición bidireccional de eventos."),
    statusRow("Google Tasks", tasksOk, "Importá y enviá tus tareas pendientes."),
    statusRow("Google Sheets", sheetsOk, "Generá una planilla con tus gastos y tareas."),
    el(
      "div",
      { style: { display: "flex", flexDirection: "column", gap: "8px", marginTop: "14px" } },
      el(
        "button",
        {
          type: "button",
          class: "btn-sky",
          style: { width: "100%" },
          onClick: async () => {
            try {
              await connectGoogleWorkspace([WORKSPACE_SCOPES.CALENDAR, WORKSPACE_SCOPES.TASKS, WORKSPACE_SCOPES.SHEETS]);
              openPcHubSheet();
            } catch (err) {
              showSnack(mapFirebaseError(err), 4000);
            }
          },
        },
        calOk ? "Reconectar / renovar permisos de Google" : "Conectar Google Workspace"
      ),
      el(
        "button",
        {
          type: "button",
          class: "btn-outlined",
          style: { width: "100%", color: "var(--sky)" },
          onClick: () => syncGoogleTasksFlow(),
        },
        "Sincronizar Google Tasks ahora"
      ),
      el(
        "button",
        {
          type: "button",
          class: "btn-outlined",
          style: { width: "100%", color: "var(--emerald)" },
          onClick: () => exportSheetsFlow(),
        },
        "Exportar gastos y tareas a Google Sheets"
      ),
      sheetUrl
        ? el(
            "a",
            {
              class: "btn-outlined",
              href: sheetUrl,
              target: "_blank",
              rel: "noopener noreferrer",
              style: { width: "100%", textDecoration: "none", color: "var(--emerald)" },
            },
            "Abrir última planilla en Sheets ↗"
          )
        : null,
      el(
        "button",
        {
          type: "button",
          class: "btn-outlined",
          style: { width: "100%" },
          onClick: downloadCsvBackup,
        },
        "Descargar respaldo CSV (Excel)"
      ),
      el(
        "a",
        {
          class: "btn-outlined",
          href: "https://calendar.google.com",
          target: "_blank",
          rel: "noopener noreferrer",
          style: { width: "100%", textDecoration: "none" },
        },
        "Abrir Google Calendar Web ↗"
      ),
      hasWorkspaceToken()
        ? el(
            "button",
            {
              type: "button",
              class: "btn-danger",
              style: { width: "100%" },
              onClick: () => {
                disconnectGoogleWorkspace();
                closeSheet();
              },
            },
            "Desconectar Google Workspace"
          )
        : null
    ),
  ]);
}

function openSettingsSheet() {
  const currIn = el(
    "select",
    {},
    el("option", { value: "ARS", selected: state.prefs.primaryCurrency === "ARS" }, "Pesos argentinos (ARS)"),
    el("option", { value: "USD", selected: state.prefs.primaryCurrency === "USD" }, "Dólares (USD)")
  );
  const briefIn = el("input", { type: "checkbox", checked: Boolean(state.prefs.morningBriefEnabled) });
  const timeVal = `${String(state.prefs.morningBriefHour).padStart(2, "0")}:${String(state.prefs.morningBriefMinute).padStart(2, "0")}`;
  const timeIn = el("input", { type: "time", value: timeVal });

  const form = el(
    "form",
    {
      onSubmit: async (e) => {
        e.preventDefault();
        const [h, m] = (timeIn.value || "08:00").split(":").map(Number);
        try {
          await savePreferences({
            primaryCurrency: currIn.value,
            morningBriefEnabled: briefIn.checked,
            morningBriefHour: Number.isFinite(h) ? h : 8,
            morningBriefMinute: Number.isFinite(m) ? m : 0,
          });
          showSnack("Ajustes guardados en la nube");
          closeSheet();
        } catch (err) {
          showSnack(mapFirebaseError(err), 4000);
        }
      },
    },
    el(
      "div",
      { class: "card-elevated", style: { marginBottom: "14px", display: "flex", alignItems: "center", gap: "12px" } },
      el("div", { class: "avatar-circle", text: (state.user?.displayName || "P").charAt(0).toUpperCase() }),
      el(
        "div",
        { style: { minWidth: "0" } },
        el("div", { style: { fontWeight: "700", fontSize: "0.95rem" }, text: state.user?.displayName || "Usuario" }),
        el("div", { style: { fontSize: "0.78rem", color: "var(--text-secondary)", overflow: "hidden", textOverflow: "ellipsis" }, text: state.user?.email || "" })
      )
    ),
    makeField("Moneda principal", currIn),
    el("label", { class: "toggle-line", style: { marginBottom: "12px" } }, el("span", { text: "Resumen matutino" }), briefIn),
    makeField("Horario preferido del resumen", timeIn),
    el(
      "div",
      { class: "sheet-actions" },
      el("button", { type: "submit", class: "btn-primary" }, "Guardar ajustes")
    )
  );

  openSheet("Ajustes", [
    form,
    el(
      "div",
      { style: { display: "flex", flexDirection: "column", gap: "8px", marginTop: "14px" } },
      el("a", { class: "btn-outlined", href: "../index.html", style: { width: "100%", textDecoration: "none" } }, "Volver a la página de descarga"),
      el(
        "button",
        {
          type: "button",
          class: "btn-danger",
          style: { width: "100%" },
          onClick: async () => {
            closeSheet();
            teardownListeners();
            clearWorkspaceToken();
            await signOut(state.auth);
          },
        },
        "Cerrar sesión"
      )
    ),
  ]);
}

// ==================== CAPTURA RÁPIDA, UNDO Y VOZ ====================
function setUndo(info) {
  state.lastUndo = info;
  $("undo-text").textContent = info.label;
  $("undo-banner").classList.remove("hidden");
  clearTimeout(state.undoTimer);
  state.undoTimer = setTimeout(clearUndo, 9000);
}

function clearUndo() {
  state.lastUndo = null;
  $("undo-banner").classList.add("hidden");
  clearTimeout(state.undoTimer);
}

async function performUndo() {
  const info = state.lastUndo;
  if (!info) return;
  clearUndo();
  try {
    if (info.kind === "expense") await deleteExpenseRecord(info.id);
    if (info.kind === "task") await deleteTaskRecord(info.id);
    if (info.kind === "material") await deleteMaterialRecord(info.id);
    if (info.kind === "event" && info.id && hasWorkspaceToken()) {
      await deleteCalendarEvent(state.workspace.token, info.id);
      await refreshCalendarEvents();
    }
    showSnack("Registro deshecho");
  } catch (err) {
    showSnack(mapFirebaseError(err));
  }
}

async function handleQuickCapture(rawText) {
  const parsed = parseQuickCapture(rawText);
  if (!parsed) return;

  try {
    if (parsed.type === "event") {
      if (hasWorkspaceToken()) {
        const created = await createCalendarEvent(state.workspace.token, parsed);
        setUndo({ kind: "event", id: created?.id || "", label: `Evento "${parsed.summary}" agendado` });
        await refreshCalendarEvents();
      } else {
        openSheet("Agendar evento detectado", [
          el("p", {
            style: { fontSize: "0.88rem", color: "var(--text-secondary)", marginBottom: "14px", lineHeight: "1.45" },
            text: `Detecté "${parsed.summary}". ¿Querés conectar Google Calendar para agendarlo o guardarlo como tarea en Pulso?`,
          }),
          el(
            "div",
            { class: "sheet-actions" },
            el(
              "button",
              {
                type: "button",
                class: "btn-outlined",
                onClick: async () => {
                  const id = await createTaskRecord({
                    title: parsed.summary,
                    notes: parsed.description,
                    priority: "MEDIUM",
                    dueAtMillis: parsed.startEpochMillis,
                  });
                  closeSheet();
                  setUndo({ kind: "task", id, label: `Tarea "${parsed.summary}" creada` });
                },
              },
              "Guardar como tarea"
            ),
            el(
              "button",
              {
                type: "button",
                class: "btn-sky",
                onClick: async () => {
                  try {
                    await connectGoogleWorkspace([WORKSPACE_SCOPES.CALENDAR, WORKSPACE_SCOPES.TASKS, WORKSPACE_SCOPES.SHEETS]);
                    const created = await createCalendarEvent(state.workspace.token, parsed);
                    closeSheet();
                    setUndo({ kind: "event", id: created?.id || "", label: `Evento "${parsed.summary}" agendado` });
                    await refreshCalendarEvents();
                  } catch (err) {
                    showSnack(mapFirebaseError(err), 4000);
                  }
                },
              },
              "Conectar Calendar"
            )
          ),
        ]);
      }
      return;
    }

    if (parsed.type === "expense") {
      const id = await createExpenseRecord(parsed);
      setUndo({
        kind: "expense",
        id,
        label: `Gasto: ${parsed.title} · ${formatMoney(parsed.amount, parsed.currency)}`,
      });
      return;
    }

    if (parsed.type === "material") {
      const id = await createMaterialRecord(parsed);
      setUndo({ kind: "material", id, label: `Material: ${parsed.name}` });
      return;
    }

    const id = await createTaskRecord(parsed);
    setUndo({ kind: "task", id, label: `Tarea: ${parsed.title}` });
  } catch (err) {
    showSnack(mapFirebaseError(err), 4000);
  }
}

function toggleVoiceDictation() {
  const Rec = window.SpeechRecognition || window.webkitSpeechRecognition;
  if (!Rec) {
    showSnack("Tu navegador no soporta dictado por voz");
    return;
  }
  const btn = $("capture-mic-btn");
  if (state.listening && state.recognition) {
    state.recognition.stop();
    return;
  }
  const rec = new Rec();
  rec.lang = "es-AR";
  rec.interimResults = false;
  rec.maxAlternatives = 1;
  state.recognition = rec;

  rec.onstart = () => {
    state.listening = true;
    btn.classList.add("listening");
    showSnack("Escuchando... hablá ahora");
  };
  rec.onresult = (e) => {
    const transcript = e.results?.[0]?.[0]?.transcript || "";
    if (transcript) {
      $("quick-capture-input").value = transcript;
      $("quick-capture-input").focus();
    }
  };
  rec.onerror = () => {
    showSnack("No se pudo capturar audio");
  };
  rec.onend = () => {
    state.listening = false;
    btn.classList.remove("listening");
  };
  rec.start();
}

// ==================== WIRE UP EVENTOS DOM ====================
function wireUi() {
  $("google-signin-btn").addEventListener("click", handleGoogleSignIn);

  document.querySelectorAll(".nav-item, .rail-item").forEach((btn) => {
    btn.addEventListener("click", () => switchTab(btn.dataset.tab));
  });

  $("pc-hub-btn").addEventListener("click", () => openPcHubSheet());
  $("settings-btn").addEventListener("click", openSettingsSheet);

  // Tab Hoy
  $("hoy-location-btn").addEventListener("click", requestUserLocation);
  $("hoy-speak-btn").addEventListener("click", toggleSpeakSummary);
  $("hoy-share-btn").addEventListener("click", shareDailySummary);
  $("hoy-goto-gastos").addEventListener("click", () => switchTab("gastos"));
  $("hoy-goto-materiales").addEventListener("click", () => switchTab("tareas", { tareasSubtab: "materiales" }));
  $("hoy-open-agenda-btn").addEventListener("click", () => switchTab("agenda"));
  $("hoy-add-task-btn").addEventListener("click", () => openTaskSheet(null));

  // Tab Agenda
  $("agenda-refresh-btn").addEventListener("click", () => refreshCalendarEvents(true));

  // Tab Gastos
  $("gastos-refresh-rate-btn").addEventListener("click", () => fetchDollarRates(true));
  document.querySelectorAll("#gastos-rate-row .chip").forEach((chip) => {
    chip.addEventListener("click", () => {
      state.rateKind = chip.dataset.rateKind;
      renderHoy();
      renderGastos();
    });
  });
  document.querySelectorAll("#gastos-filter-row .chip").forEach((chip) => {
    chip.addEventListener("click", () => {
      state.expenseFilter = chip.dataset.expFilter;
      renderGastos();
    });
  });

  // Tab Tareas / Materiales
  $("seg-tareas-btn").addEventListener("click", () => {
    state.tareasSubtab = "tareas";
    switchTab("tareas");
  });
  $("seg-materiales-btn").addEventListener("click", () => {
    state.tareasSubtab = "materiales";
    switchTab("tareas");
  });
  $("tareas-sync-gtasks-btn").addEventListener("click", syncGoogleTasksFlow);
  $("tareas-open-pc-btn").addEventListener("click", () => openPcHubSheet());

  document.querySelectorAll("#materiales-filter-row .chip").forEach((chip) => {
    chip.addEventListener("click", () => {
      state.materialFilter = chip.dataset.matFilter;
      renderTareasMateriales();
    });
  });
  $("materiales-reset-btn").addEventListener("click", () => resetAllMaterials().catch((err) => showSnack(mapFirebaseError(err))));
  $("materiales-seed-btn").addEventListener("click", () => seedStarterMaterials().catch((err) => showSnack(mapFirebaseError(err))));

  // FAB
  $("main-fab").addEventListener("click", () => {
    if (state.tab === "agenda") return openEventSheet(null);
    if (state.tab === "gastos") return openExpenseSheet(null);
    if (state.tab === "tareas") {
      return state.tareasSubtab === "materiales" ? openMaterialSheet(null) : openTaskSheet(null);
    }
  });

  // QuickCapture + Undo + Dictado
  $("undo-btn").addEventListener("click", performUndo);
  $("undo-dismiss-btn").addEventListener("click", clearUndo);
  $("capture-mic-btn").addEventListener("click", toggleVoiceDictation);
  $("quick-capture-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const input = $("quick-capture-input");
    const text = input.value.trim();
    if (!text) return;
    input.value = "";
    await handleQuickCapture(text);
  });

  // Cerrar sheet tocando afuera o con Escape
  $("sheet-backdrop").addEventListener("click", (e) => {
    if (e.target === $("sheet-backdrop")) closeSheet();
  });
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape" && !$("sheet-backdrop").classList.contains("hidden")) {
      closeSheet();
    }
  });
}

// ==================== BOOTSTRAP ====================
function bootFirebase() {
  const cfg = getActiveFirebaseConfig();
  if (!isConfigValid(cfg)) {
    showView("view-setup");
    return;
  }

  try {
    state.app = initializeApp(cfg);
    state.auth = getAuth(state.app);
    state.db = initializeFirestore(state.app, { ignoreUndefinedProperties: true }, FIRESTORE_DATABASE_ID);
  } catch (err) {
    $("setup-error").textContent = mapFirebaseError(err);
    $("setup-error").classList.remove("hidden");
    showView("view-setup");
    return;
  }

  const stored = loadStoredWorkspaceToken();
  if (stored) {
    state.workspace.token = stored.token;
    state.workspace.scopes = Array.isArray(stored.scopes) ? stored.scopes : [];
    state.workspace.expiresAt = stored.expiresAt;
  }

  getRedirectResult(state.auth).catch((err) => {
    if (err && err.code) {
      $("auth-error").textContent = mapFirebaseError(err);
      $("auth-error").classList.remove("hidden");
    }
  });

  onAuthStateChanged(state.auth, (user) => {
    state.user = user || null;
    if (!user) {
      teardownListeners();
      state.expenses = [];
      state.tasks = [];
      state.materials = [];
      showView("view-auth");
      return;
    }

    showView("view-app");
    updateTopBarStatus();
    subscribeUserData(user.uid);
    fetchDollarRates(false);
    fetchWeather(getSavedLocation(), false);
    if (hasWorkspaceToken()) {
      refreshCalendarEvents(false);
    }
  });
}

// Service Worker
if ("serviceWorker" in navigator) {
  window.addEventListener("load", () => {
    navigator.serviceWorker.register("./sw.js?v=3").catch(() => {
      // ignore SW registration failure in unsupported contexts
    });
  });
}

setupFormInit();
wireUi();
bootFirebase();
