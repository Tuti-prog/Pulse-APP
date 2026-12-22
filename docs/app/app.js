import { initializeApp } from "https://www.gstatic.com/firebasejs/11.6.1/firebase-app.js";
import {
  getAuth,
  GoogleAuthProvider,
  onAuthStateChanged,
  signInWithPopup,
  signInWithRedirect,
  getRedirectResult,
  signOut,
} from "https://www.gstatic.com/firebasejs/11.6.1/firebase-auth.js";
import {
  getFirestore,
  collection,
  doc,
  addDoc,
  setDoc,
  updateDoc,
  deleteDoc,
  getDoc,
  onSnapshot,
  query,
  orderBy,
  serverTimestamp,
  writeBatch,
} from "https://www.gstatic.com/firebasejs/11.6.1/firebase-firestore.js";
import { FIREBASE_CONFIG, FIRESTORE_DATABASE_ID } from "./firebase-config.js?v=2";
import { parseQuickCapture } from "./parser.js";

const LOCAL_CONFIG_KEY = "pulso_web_firebase_override";
const LOCAL_RATE_KEY = "pulso_web_rate_kind";

const CATEGORY_LABELS = {
  COMIDA: "Comida",
  TRANSPORTE: "Transporte",
  SERVICIOS: "Servicios",
  COMPRAS: "Compras",
  SALUD: "Salud",
  OCIO: "Ocio",
  OTROS: "Otros",
};

const CATEGORY_COLORS = {
  COMIDA: "#2ee59d",
  TRANSPORTE: "#f5b749",
  SERVICIOS: "#64b5f6",
  COMPRAS: "#c084fc",
  SALUD: "#fb7185",
  OCIO: "#38bdf8",
  OTROS: "#94a3b8",
};

const PRIORITY_LABELS = {
  HIGH: "Alta",
  MEDIUM: "Media",
  LOW: "Baja",
};

const ROUTINE_LABELS = {
  DIARIO: "Diario",
  TRABAJO: "Trabajo",
  SALIDA: "Salida",
};

const state = {
  auth: null,
  db: null,
  user: null,
  unsubs: [],
  activeTab: "hoy",
  rateKind: localStorage.getItem(LOCAL_RATE_KEY) || "MEP",
  rates: { oficialSell: 0, mepSell: 0, blueSell: 0, updatedLabel: "" },
  taskFilter: "PENDING",
  materialFilter: "ALL",
  expenses: [],
  tasks: [],
  materials: [],
  preferences: {
    primaryCurrency: "ARS",
    morningBriefEnabled: true,
    morningBriefHour: 8,
    morningBriefMinute: 0,
  },
};

// ---------- Helpers seguros de DOM ----------
function el(tag, attrs = {}, children = []) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(attrs)) {
    if (key === "class") node.className = value;
    else if (key === "text") node.textContent = value;
    else if (key.startsWith("on") && typeof value === "function") {
      node.addEventListener(key.slice(2), value);
    } else if (value !== null && value !== undefined && value !== false) {
      node.setAttribute(key, value === true ? "" : String(value));
    }
  }
  for (const child of Array.isArray(children) ? children : [children]) {
    if (child === null || child === undefined || child === false) continue;
    node.append(child instanceof Node ? child : document.createTextNode(String(child)));
  }
  return node;
}

function showView(viewId) {
  ["view-loading", "view-setup", "view-auth", "view-app"].forEach((id) => {
    document.getElementById(id)?.classList.toggle("hidden", id !== viewId);
  });
}

let toastTimer = null;
function showToast(message) {
  const toast = document.getElementById("toast");
  if (!toast) return;
  toast.textContent = message;
  toast.classList.add("show");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => toast.classList.remove("show"), 2600);
}

function formatMoney(amount, currency = "ARS") {
  const num = Number(amount) || 0;
  const isUsd = currency === "USD";
  const formatted = new Intl.NumberFormat("es-AR", {
    minimumFractionDigits: isUsd && num % 1 !== 0 ? 2 : 0,
    maximumFractionDigits: 2,
  }).format(num);
  return `${isUsd ? "US$" : "$"} ${formatted}`;
}

function formatShortDate(millis) {
  if (!millis) return "";
  try {
    return new Date(millis).toLocaleDateString("es-AR", {
      day: "numeric",
      month: "short",
    });
  } catch {
    return "";
  }
}

function activeUsdToArsRate() {
  const { oficialSell, mepSell, blueSell } = state.rates;
  const fallback = mepSell > 0 ? mepSell : blueSell > 0 ? blueSell : oficialSell > 0 ? oficialSell : 0;
  if (state.rateKind === "BLUE") return blueSell > 0 ? blueSell : fallback;
  if (state.rateKind === "OFICIAL") return oficialSell > 0 ? oficialSell : fallback;
  return fallback;
}

function computeTotalsArs(expenses) {
  const rate = activeUsdToArsRate();
  let arsSum = 0;
  let usdSum = 0;
  for (const exp of expenses) {
    if (exp.currency === "USD") usdSum += Number(exp.amount) || 0;
    else arsSum += Number(exp.amount) || 0;
  }
  const usdEq = usdSum > 0 && rate > 0 ? usdSum * rate : usdSum === 0 ? 0 : null;
  return {
    arsSum,
    usdSum,
    usdEq,
    combined: arsSum + (usdEq || 0),
    rate,
    hasUnconvertedUsd: usdSum > 0 && rate <= 0,
  };
}

function getEffectiveFirebaseConfig() {
  let override = null;
  try {
    override = JSON.parse(localStorage.getItem(LOCAL_CONFIG_KEY) || "null");
  } catch {
    override = null;
  }
  return {
    ...FIREBASE_CONFIG,
    ...(override && typeof override === "object" ? override : {}),
  };
}

function isValidWebAppId(appId) {
  return typeof appId === "string" && appId.includes(":web:") && appId.trim().length > 10;
}

// ---------- Cotización del dólar ----------
async function fetchExchangeRates(notify = false) {
  try {
    const res = await fetch("https://dolarapi.com/v1/dolares");
    if (!res.ok) throw new Error("No se pudo obtener cotización");
    const quotes = await res.json();
    const oficial = quotes.find((q) => q.casa === "oficial")?.venta || 0;
    const mep = quotes.find((q) => q.casa === "bolsa")?.venta || 0;
    const blue = quotes.find((q) => q.casa === "blue")?.venta || 0;
    const updated = quotes.find((q) => q.fechaActualizacion)?.fechaActualizacion || "";
    state.rates = {
      oficialSell: Number(oficial) || 0,
      mepSell: Number(mep) || 0,
      blueSell: Number(blue) || 0,
      updatedLabel: updated ? updated.slice(0, 16).replace("T", " ") : "Hoy",
    };
    renderAll();
    if (notify) showToast("Cotización del dólar actualizada");
  } catch {
    if (notify) showToast("No se pudo actualizar el dólar");
  }
}

// ---------- Firestore Listeners ----------
function clearListeners() {
  while (state.unsubs.length > 0) {
    const unsub = state.unsubs.pop();
    try {
      unsub();
    } catch {
      // ignore
    }
  }
}

function startListeners(uid) {
  clearListeners();
  const db = state.db;

  state.unsubs.push(
    onSnapshot(
      query(collection(db, "users", uid, "expenses"), orderBy("occurredAtMillis", "desc")),
      (snap) => {
        state.expenses = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
        renderAll();
      },
      (err) => {
        console.error("Expenses listener error:", err);
        showToast("Error leyendo gastos: " + err.message);
      }
    )
  );

  state.unsubs.push(
    onSnapshot(
      query(collection(db, "users", uid, "tasks"), orderBy("createdAt", "desc")),
      (snap) => {
        state.tasks = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
        renderAll();
      },
      (err) => {
        console.error("Tasks listener error:", err);
        showToast("Error leyendo tareas: " + err.message);
      }
    )
  );

  state.unsubs.push(
    onSnapshot(
      query(collection(db, "users", uid, "materials"), orderBy("createdAt", "asc")),
      (snap) => {
        state.materials = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
        renderAll();
      },
      (err) => {
        console.error("Materials listener error:", err);
        showToast("Error leyendo materiales: " + err.message);
      }
    )
  );

  state.unsubs.push(
    onSnapshot(
      doc(db, "users", uid, "preferences", "settings"),
      (snap) => {
        if (snap.exists()) {
          state.preferences = { ...state.preferences, ...snap.data() };
        }
      },
      () => {}
    )
  );
}

// ---------- Escrituras en Firestore (estrictamente compatibles con firestore.rules) ----------
async function createExpense({ title, amount, currency, category, occurredAtMillis, note = "" }) {
  const uid = state.user.uid;
  const cleanTitle = String(title || "").trim().slice(0, 120);
  const numAmount = Number(amount);
  const cleanNote = String(note || "").trim().slice(0, 300);
  const payload = {
    userId: uid,
    title: cleanTitle,
    amount: numAmount,
    currency: currency === "USD" ? "USD" : "ARS",
    category: CATEGORY_LABELS[category] ? category : "OTROS",
    occurredAtMillis: Math.round(Number(occurredAtMillis) || Date.now()),
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };
  if (cleanNote) payload.note = cleanNote;
  await addDoc(collection(state.db, "users", uid, "expenses"), payload);
}

async function updateExpenseById(id, { title, amount, currency, category, occurredAtMillis, note = "" }) {
  const uid = state.user.uid;
  await updateDoc(doc(state.db, "users", uid, "expenses", id), {
    title: String(title || "").trim().slice(0, 120),
    amount: Number(amount),
    currency: currency === "USD" ? "USD" : "ARS",
    category: CATEGORY_LABELS[category] ? category : "OTROS",
    occurredAtMillis: Math.round(Number(occurredAtMillis) || Date.now()),
    note: String(note || "").trim().slice(0, 300),
    updatedAt: serverTimestamp(),
  });
}

async function deleteExpenseById(id) {
  await deleteDoc(doc(state.db, "users", state.user.uid, "expenses", id));
}

async function createTask({ title, notes = "", priority = "MEDIUM", dueAtMillis = 0 }) {
  const uid = state.user.uid;
  const cleanNotes = String(notes || "").trim().slice(0, 500);
  const payload = {
    userId: uid,
    title: String(title || "").trim().slice(0, 160),
    priority: PRIORITY_LABELS[priority] ? priority : "MEDIUM",
    completed: false,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };
  if (cleanNotes) payload.notes = cleanNotes;
  if (dueAtMillis > 0) payload.dueAtMillis = Math.round(dueAtMillis);
  await addDoc(collection(state.db, "users", uid, "tasks"), payload);
}

async function updateTaskById(id, { title, notes = "", priority = "MEDIUM", dueAtMillis = 0, completed = false }) {
  const uid = state.user.uid;
  await updateDoc(doc(state.db, "users", uid, "tasks", id), {
    title: String(title || "").trim().slice(0, 160),
    notes: String(notes || "").trim().slice(0, 500),
    priority: PRIORITY_LABELS[priority] ? priority : "MEDIUM",
    dueAtMillis: Math.max(0, Math.round(Number(dueAtMillis) || 0)),
    completed: Boolean(completed),
    updatedAt: serverTimestamp(),
  });
}

async function toggleTask(id, completed) {
  await updateDoc(doc(state.db, "users", state.user.uid, "tasks", id), {
    completed: Boolean(completed),
    updatedAt: serverTimestamp(),
  });
}

async function deleteTaskById(id) {
  await deleteDoc(doc(state.db, "users", state.user.uid, "tasks", id));
}

async function createMaterial({ name, category = "Esenciales", routineGroup = "DIARIO", essential = true }) {
  const uid = state.user.uid;
  await addDoc(collection(state.db, "users", uid, "materials"), {
    userId: uid,
    name: String(name || "").trim().slice(0, 120),
    category: (String(category || "").trim() || "Esenciales").slice(0, 60),
    routineGroup: ROUTINE_LABELS[routineGroup] ? routineGroup : "DIARIO",
    packed: false,
    essential: Boolean(essential),
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });
}

async function updateMaterialById(id, { name, category = "Esenciales", routineGroup = "DIARIO", essential = true }) {
  await updateDoc(doc(state.db, "users", state.user.uid, "materials", id), {
    name: String(name || "").trim().slice(0, 120),
    category: (String(category || "").trim() || "Esenciales").slice(0, 60),
    routineGroup: ROUTINE_LABELS[routineGroup] ? routineGroup : "DIARIO",
    essential: Boolean(essential),
    updatedAt: serverTimestamp(),
  });
}

async function toggleMaterial(id, packed) {
  await updateDoc(doc(state.db, "users", state.user.uid, "materials", id), {
    packed: Boolean(packed),
    updatedAt: serverTimestamp(),
  });
}

async function deleteMaterialById(id) {
  await deleteDoc(doc(state.db, "users", state.user.uid, "materials", id));
}

async function resetAllMaterials() {
  const packedItems = state.materials.filter((m) => m.packed);
  if (packedItems.length === 0) {
    showToast("Todos los materiales ya están sin marcar");
    return;
  }
  const uid = state.user.uid;
  const batch = writeBatch(state.db);
  for (const item of packedItems) {
    batch.update(doc(state.db, "users", uid, "materials", item.id), {
      packed: false,
      updatedAt: serverTimestamp(),
    });
  }
  await batch.commit();
  showToast("Lista de materiales reiniciada");
}

async function savePrimaryCurrency(currency) {
  const uid = state.user.uid;
  const ref = doc(state.db, "users", uid, "preferences", "settings");
  const snap = await getDoc(ref);
  if (snap.exists()) {
    await updateDoc(ref, {
      primaryCurrency: currency === "USD" ? "USD" : "ARS",
      morningBriefEnabled: Boolean(state.preferences.morningBriefEnabled),
      morningBriefHour: Number(state.preferences.morningBriefHour) || 8,
      morningBriefMinute: Number(state.preferences.morningBriefMinute) || 0,
      updatedAt: serverTimestamp(),
    });
  } else {
    await setDoc(ref, {
      userId: uid,
      primaryCurrency: currency === "USD" ? "USD" : "ARS",
      morningBriefEnabled: true,
      morningBriefHour: 8,
      morningBriefMinute: 0,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
  }
  showToast("Preferencia guardada");
}

// ---------- Renderizado ----------
function currentMonthExpenses() {
  const now = new Date();
  return state.expenses.filter((exp) => {
    const d = new Date(Number(exp.occurredAtMillis) || 0);
    return d.getFullYear() === now.getFullYear() && d.getMonth() === now.getMonth();
  });
}

function buildBreakdownText(totals) {
  const parts = [];
  if (totals.arsSum > 0) parts.push(formatMoney(totals.arsSum, "ARS"));
  if (totals.usdSum > 0) {
    if (totals.usdEq !== null) {
      parts.push(`${formatMoney(totals.usdSum, "USD")} (≈ ${formatMoney(totals.usdEq, "ARS")})`);
    } else {
      parts.push(`${formatMoney(totals.usdSum, "USD")} (sin cotización)`);
    }
  }
  if (parts.length === 0) return "Todavía no hay gastos este mes";
  return parts.join(" + ");
}

function renderExpenseCard(exp, rate) {
  const equiv = exp.currency === "USD" && rate > 0 ? formatMoney(Number(exp.amount) * rate, "ARS") : "";
  return el("div", { class: "item-card" }, [
    el("div", { class: "item-main", onclick: () => openExpenseSheet(exp) }, [
      el("div", { class: "item-title", text: exp.title }),
      el("div", { class: "item-meta" }, [
        el("span", { class: "badge badge-cat", text: CATEGORY_LABELS[exp.category] || "Otros" }),
        exp.currency === "USD" ? el("span", { class: "badge badge-usd", text: "USD" }) : null,
        el("span", { text: formatShortDate(exp.occurredAtMillis) }),
      ]),
    ]),
    el("div", { class: "item-right", onclick: () => openExpenseSheet(exp), style: "cursor:pointer;" }, [
      el("div", { class: "item-amount", text: formatMoney(exp.amount, exp.currency) }),
      equiv ? el("div", { class: "item-equiv", text: `≈ ${equiv}` }) : null,
    ]),
  ]);
}

function renderTaskCard(task) {
  const pClass = task.priority === "HIGH" ? "badge-high" : task.priority === "LOW" ? "badge-low" : "badge-medium";
  return el("div", { class: "item-card" }, [
    el(
      "button",
      {
        type: "button",
        class: `check-btn ${task.completed ? "checked" : ""}`,
        "aria-label": task.completed ? "Marcar pendiente" : "Marcar completada",
        onclick: async () => {
          try {
            await toggleTask(task.id, !task.completed);
          } catch (e) {
            showToast("No se pudo actualizar: " + e.message);
          }
        },
      },
      [el("span", { class: "check-circle", text: "✓" })]
    ),
    el("div", { class: "item-main", onclick: () => openTaskSheet(task) }, [
      el("div", { class: `item-title ${task.completed ? "done" : ""}`, text: task.title }),
      el("div", { class: "item-meta" }, [
        el("span", { class: `badge ${pClass}`, text: PRIORITY_LABELS[task.priority] || "Media" }),
        task.dueAtMillis > 0 ? el("span", { text: formatShortDate(task.dueAtMillis) }) : null,
      ]),
    ]),
  ]);
}

function renderMaterialCard(mat) {
  return el("div", { class: "item-card" }, [
    el(
      "button",
      {
        type: "button",
        class: `check-btn ${mat.packed ? "checked" : ""}`,
        "aria-label": mat.packed ? "Desmarcar material" : "Marcar listo",
        onclick: async () => {
          try {
            await toggleMaterial(mat.id, !mat.packed);
          } catch (e) {
            showToast("No se pudo actualizar: " + e.message);
          }
        },
      },
      [el("span", { class: "check-circle", text: "✓" })]
    ),
    el("div", { class: "item-main", onclick: () => openMaterialSheet(mat) }, [
      el("div", { class: `item-title ${mat.packed ? "done" : ""}`, text: mat.name }),
      el("div", { class: "item-meta" }, [
        el("span", { class: "badge badge-cat", text: ROUTINE_LABELS[mat.routineGroup] || "Diario" }),
        el("span", { text: mat.category || "Esenciales" }),
      ]),
    ]),
  ]);
}

function renderAll() {
  const monthExps = currentMonthExpenses();
  const totals = computeTotalsArs(monthExps);

  // Tab: Hoy
  document.getElementById("hoy-rate-tag").textContent = state.rateKind;
  document.getElementById("hoy-total-ars").textContent = formatMoney(totals.combined, "ARS");
  document.getElementById("hoy-breakdown").textContent = buildBreakdownText(totals);

  const ratesStrip = document.getElementById("hoy-rates-strip");
  ratesStrip.replaceChildren();
  const rateDefs = [
    ["MEP", state.rates.mepSell],
    ["BLUE", state.rates.blueSell],
    ["OFICIAL", state.rates.oficialSell],
  ];
  for (const [kind, val] of rateDefs) {
    ratesStrip.append(
      el(
        "button",
        {
          type: "button",
          class: `chip ${state.rateKind === kind ? "active" : ""}`,
          text: val > 0 ? `${kind} ${formatMoney(val, "ARS")}` : kind,
          onclick: () => {
            state.rateKind = kind;
            localStorage.setItem(LOCAL_RATE_KEY, kind);
            renderAll();
          },
        }
      )
    );
  }

  const pendingTasks = state.tasks.filter((t) => !t.completed);
  const packedMats = state.materials.filter((m) => m.packed);
  document.getElementById("hoy-pending-tasks").textContent = String(pendingTasks.length);
  document.getElementById("hoy-materials-progress").textContent = `${packedMats.length}/${state.materials.length}`;

  const hoyTasks = document.getElementById("hoy-tasks-list");
  hoyTasks.replaceChildren();
  if (pendingTasks.length === 0) {
    hoyTasks.append(el("div", { class: "empty-state", text: "No tenés tareas pendientes." }));
  } else {
    pendingTasks.slice(0, 4).forEach((t) => hoyTasks.append(renderTaskCard(t)));
  }

  const hoyExps = document.getElementById("hoy-expenses-list");
  hoyExps.replaceChildren();
  if (state.expenses.length === 0) {
    hoyExps.append(el("div", { class: "empty-state", text: "Aún no registraste gastos. Probá la barra de arriba." }));
  } else {
    state.expenses.slice(0, 4).forEach((e) => hoyExps.append(renderExpenseCard(e, totals.rate)));
  }

  // Tab: Gastos
  document.getElementById("gastos-count").textContent = `${monthExps.length} mov.`;
  document.getElementById("gastos-total-ars").textContent = formatMoney(totals.combined, "ARS");
  document.getElementById("gastos-breakdown").textContent = buildBreakdownText(totals);

  document.querySelectorAll("#gastos-rate-selector .chip").forEach((btn) => {
    btn.classList.toggle("active", btn.getAttribute("data-rate-kind") === state.rateKind);
  });

  const catBars = document.getElementById("gastos-cat-bars");
  catBars.replaceChildren();
  if (monthExps.length > 0 && totals.combined > 0) {
    const sums = {};
    for (const e of monthExps) {
      const arsVal = e.currency === "USD" ? (totals.rate > 0 ? Number(e.amount) * totals.rate : 0) : Number(e.amount);
      sums[e.category] = (sums[e.category] || 0) + arsVal;
    }
    const sorted = Object.entries(sums).filter(([, v]) => v > 0).sort((a, b) => b[1] - a[1]).slice(0, 4);
    for (const [cat, val] of sorted) {
      const pct = Math.min(100, Math.round((val / totals.combined) * 100));
      catBars.append(
        el("div", {}, [
          el("div", { class: "cat-row-head" }, [
            el("span", { text: `${CATEGORY_LABELS[cat] || "Otros"} (${pct}%)` }),
            el("span", { text: formatMoney(val, "ARS") }),
          ]),
          el("div", { class: "cat-track" }, [
            el("div", {
              class: "cat-fill",
              style: `width:${pct}%; background:${CATEGORY_COLORS[cat] || "#2ee59d"};`,
            }),
          ]),
        ])
      );
    }
    catBars.classList.toggle("hidden", sorted.length === 0);
  } else {
    catBars.classList.add("hidden");
  }

  const gastosList = document.getElementById("gastos-list");
  gastosList.replaceChildren();
  if (state.expenses.length === 0) {
    gastosList.append(el("div", { class: "empty-state", text: "Tocá “+ Agregar gasto” para cargar el primero." }));
  } else {
    state.expenses.forEach((e) => gastosList.append(renderExpenseCard(e, totals.rate)));
  }

  // Tab: Tareas
  document.querySelectorAll("#tareas-filter-row .chip").forEach((btn) => {
    btn.classList.toggle("active", btn.getAttribute("data-task-filter") === state.taskFilter);
  });
  const filteredTasks = state.tasks.filter((t) => {
    if (state.taskFilter === "PENDING") return !t.completed;
    if (state.taskFilter === "DONE") return t.completed;
    return true;
  });
  const tareasList = document.getElementById("tareas-list");
  tareasList.replaceChildren();
  if (filteredTasks.length === 0) {
    tareasList.append(el("div", { class: "empty-state", text: "Sin tareas en esta vista." }));
  } else {
    filteredTasks.forEach((t) => tareasList.append(renderTaskCard(t)));
  }

  // Tab: Materiales
  document.querySelectorAll("#materiales-filter-row .chip").forEach((btn) => {
    btn.classList.toggle("active", btn.getAttribute("data-mat-filter") === state.materialFilter);
  });
  const filteredMats = state.materials.filter((m) =>
    state.materialFilter === "ALL" ? true : m.routineGroup === state.materialFilter
  );
  const matsList = document.getElementById("materiales-list");
  matsList.replaceChildren();
  if (filteredMats.length === 0) {
    matsList.append(el("div", { class: "empty-state", text: "Agregá materiales que no quieras olvidar." }));
  } else {
    filteredMats.forEach((m) => matsList.append(renderMaterialCard(m)));
  }
}

// ---------- Bottom Sheets (Formularios CRUD) ----------
function openSheet(titleText, contentNodes) {
  const backdrop = document.getElementById("sheet-backdrop");
  const body = document.getElementById("sheet-body");
  body.replaceChildren(el("h2", { class: "sheet-title", text: titleText }), ...contentNodes);
  backdrop.classList.remove("hidden");
}

function closeSheet() {
  document.getElementById("sheet-backdrop").classList.add("hidden");
}

function openExpenseSheet(existing = null) {
  const titleInput = el("input", { type: "text", required: true, maxlength: "120", value: existing?.title || "", placeholder: "Ej: Almuerzo" });
  const amountInput = el("input", { type: "number", step: "0.01", min: "0.01", required: true, value: existing ? existing.amount : "", placeholder: "0" });
  const currencySelect = el("select", {}, [
    el("option", { value: "ARS", text: "Pesos (ARS)" }),
    el("option", { value: "USD", text: "Dólares (USD)" }),
  ]);
  currencySelect.value = existing?.currency || "ARS";

  const catSelect = el("select", {}, Object.entries(CATEGORY_LABELS).map(([k, v]) => el("option", { value: k, text: v })));
  catSelect.value = existing?.category || "COMIDA";

  const dateVal = existing?.occurredAtMillis ? new Date(existing.occurredAtMillis) : new Date();
  const isoLocal = new Date(dateVal.getTime() - dateVal.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
  const dateInput = el("input", { type: "date", value: isoLocal });
  const noteInput = el("textarea", { maxlength: "300", placeholder: "Opcional" });
  noteInput.value = existing?.note || "";

  const form = el(
    "form",
    {
      onsubmit: async (ev) => {
        ev.preventDefault();
        const [y, m, d] = (dateInput.value || isoLocal).split("-").map(Number);
        const millis = new Date(y, (m || 1) - 1, d || 1, 12, 0, 0).getTime();
        const data = {
          title: titleInput.value,
          amount: Number(amountInput.value),
          currency: currencySelect.value,
          category: catSelect.value,
          occurredAtMillis: millis,
          note: noteInput.value,
        };
        try {
          if (existing) await updateExpenseById(existing.id, data);
          else await createExpense(data);
          closeSheet();
          showToast(existing ? "Gasto actualizado" : "Gasto agregado");
        } catch (err) {
          showToast("Error guardando gasto: " + err.message);
        }
      },
    },
    [
      el("div", { class: "field" }, [el("label", { text: "Concepto" }), titleInput]),
      el("div", { class: "field-row" }, [
        el("div", { class: "field" }, [el("label", { text: "Monto" }), amountInput]),
        el("div", { class: "field" }, [el("label", { text: "Moneda" }), currencySelect]),
      ]),
      el("div", { class: "field-row" }, [
        el("div", { class: "field" }, [el("label", { text: "Categoría" }), catSelect]),
        el("div", { class: "field" }, [el("label", { text: "Fecha" }), dateInput]),
      ]),
      el("div", { class: "field" }, [el("label", { text: "Nota" }), noteInput]),
      el("div", { class: "sheet-actions" }, [
        existing
          ? el("button", {
              type: "button",
              class: "btn-danger",
              text: "Eliminar",
              onclick: async () => {
                try {
                  await deleteExpenseById(existing.id);
                  closeSheet();
                  showToast("Gasto eliminado");
                } catch (err) {
                  showToast("Error eliminando: " + err.message);
                }
              },
            })
          : null,
        el("button", { type: "button", class: "btn-secondary", text: "Cancelar", onclick: closeSheet }),
        el("button", { type: "submit", class: "btn-primary", text: existing ? "Guardar" : "Agregar" }),
      ]),
    ]
  );

  openSheet(existing ? "Editar gasto" : "Nuevo gasto", [form]);
}

function openTaskSheet(existing = null) {
  const titleInput = el("input", { type: "text", required: true, maxlength: "160", value: existing?.title || "", placeholder: "Ej: Comprar café" });
  const prioSelect = el("select", {}, Object.entries(PRIORITY_LABELS).map(([k, v]) => el("option", { value: k, text: v })));
  prioSelect.value = existing?.priority || "MEDIUM";
  const dueVal = existing?.dueAtMillis > 0 ? new Date(existing.dueAtMillis) : null;
  const dueIso = dueVal ? new Date(dueVal.getTime() - dueVal.getTimezoneOffset() * 60000).toISOString().slice(0, 10) : "";
  const dueInput = el("input", { type: "date", value: dueIso });
  const notesInput = el("textarea", { maxlength: "500", placeholder: "Detalle opcional" });
  notesInput.value = existing?.notes || "";

  const form = el(
    "form",
    {
      onsubmit: async (ev) => {
        ev.preventDefault();
        let dueMillis = 0;
        if (dueInput.value) {
          const [y, m, d] = dueInput.value.split("-").map(Number);
          dueMillis = new Date(y, m - 1, d, 10, 0, 0).getTime();
        }
        const data = {
          title: titleInput.value,
          priority: prioSelect.value,
          dueAtMillis: dueMillis,
          notes: notesInput.value,
          completed: existing?.completed || false,
        };
        try {
          if (existing) await updateTaskById(existing.id, data);
          else await createTask(data);
          closeSheet();
          showToast(existing ? "Tarea actualizada" : "Tarea creada");
        } catch (err) {
          showToast("Error guardando tarea: " + err.message);
        }
      },
    },
    [
      el("div", { class: "field" }, [el("label", { text: "Título" }), titleInput]),
      el("div", { class: "field-row" }, [
        el("div", { class: "field" }, [el("label", { text: "Prioridad" }), prioSelect]),
        el("div", { class: "field" }, [el("label", { text: "Fecha límite" }), dueInput]),
      ]),
      el("div", { class: "field" }, [el("label", { text: "Notas" }), notesInput]),
      el("div", { class: "sheet-actions" }, [
        existing
          ? el("button", {
              type: "button",
              class: "btn-danger",
              text: "Eliminar",
              onclick: async () => {
                try {
                  await deleteTaskById(existing.id);
                  closeSheet();
                  showToast("Tarea eliminada");
                } catch (err) {
                  showToast("Error eliminando: " + err.message);
                }
              },
            })
          : null,
        el("button", { type: "button", class: "btn-secondary", text: "Cancelar", onclick: closeSheet }),
        el("button", { type: "submit", class: "btn-primary", text: existing ? "Guardar" : "Crear" }),
      ]),
    ]
  );

  openSheet(existing ? "Editar tarea" : "Nueva tarea", [form]);
}

function openMaterialSheet(existing = null) {
  const nameInput = el("input", { type: "text", required: true, maxlength: "120", value: existing?.name || "", placeholder: "Ej: Cargador USB-C" });
  const catInput = el("input", { type: "text", maxlength: "60", value: existing?.category || "Esenciales", placeholder: "Esenciales" });
  const groupSelect = el("select", {}, Object.entries(ROUTINE_LABELS).map(([k, v]) => el("option", { value: k, text: v })));
  groupSelect.value = existing?.routineGroup || "DIARIO";
  const essentialCheck = el("input", { type: "checkbox" });
  essentialCheck.checked = existing ? Boolean(existing.essential) : true;

  const form = el(
    "form",
    {
      onsubmit: async (ev) => {
        ev.preventDefault();
        const data = {
          name: nameInput.value,
          category: catInput.value,
          routineGroup: groupSelect.value,
          essential: essentialCheck.checked,
        };
        try {
          if (existing) await updateMaterialById(existing.id, data);
          else await createMaterial(data);
          closeSheet();
          showToast(existing ? "Material actualizado" : "Material agregado");
        } catch (err) {
          showToast("Error guardando material: " + err.message);
        }
      },
    },
    [
      el("div", { class: "field" }, [el("label", { text: "Nombre" }), nameInput]),
      el("div", { class: "field-row" }, [
        el("div", { class: "field" }, [el("label", { text: "Rutina" }), groupSelect]),
        el("div", { class: "field" }, [el("label", { text: "Categoría" }), catInput]),
      ]),
      el("div", { class: "field" }, [
        el("label", { class: "toggle-line" }, [el("span", { text: "Esencial diario" }), essentialCheck]),
      ]),
      el("div", { class: "sheet-actions" }, [
        existing
          ? el("button", {
              type: "button",
              class: "btn-danger",
              text: "Eliminar",
              onclick: async () => {
                try {
                  await deleteMaterialById(existing.id);
                  closeSheet();
                  showToast("Material eliminado");
                } catch (err) {
                  showToast("Error eliminando: " + err.message);
                }
              },
            })
          : null,
        el("button", { type: "button", class: "btn-secondary", text: "Cancelar", onclick: closeSheet }),
        el("button", { type: "submit", class: "btn-primary", text: existing ? "Guardar" : "Agregar" }),
      ]),
    ]
  );

  openSheet(existing ? "Editar material" : "Nuevo material", [form]);
}

function openAccountSheet() {
  const user = state.user;
  const currencySelect = el("select", {}, [
    el("option", { value: "ARS", text: "Pesos (ARS)" }),
    el("option", { value: "USD", text: "Dólares (USD)" }),
  ]);
  currencySelect.value = state.preferences.primaryCurrency || "ARS";
  currencySelect.addEventListener("change", () => savePrimaryCurrency(currencySelect.value).catch((e) => showToast(e.message)));

  const nodes = [
    el("div", { class: "item-card", style: "margin-bottom:14px;" }, [
      el("div", { class: "item-main" }, [
        el("div", { class: "item-title", text: user?.displayName || "Usuario de Pulso" }),
        el("div", { class: "item-meta", text: user?.email || "" }),
      ]),
    ]),
    el("div", { class: "field" }, [el("label", { text: "Moneda principal de la cuenta" }), currencySelect]),
    el("div", { class: "ios-tip", style: "margin-top:0; margin-bottom:14px;" }, [
      "En iPhone: abrí Safari → botón Compartir → “Agregar a inicio” para usar Pulso en pantalla completa. ",
      el("a", { href: "../index.html", text: "Ir a la web principal" }),
    ]),
    el("div", { class: "sheet-actions" }, [
      el("button", { type: "button", class: "btn-secondary", text: "Cerrar", onclick: closeSheet }),
      el("button", {
        type: "button",
        class: "btn-danger",
        text: "Cerrar sesión",
        onclick: async () => {
          closeSheet();
          clearListeners();
          await signOut(state.auth);
        },
      }),
    ]),
  ];

  openSheet("Cuenta y ajustes", nodes);
}

// ---------- Eventos globales ----------
function bindUiEvents() {
  document.getElementById("sheet-backdrop").addEventListener("click", (ev) => {
    if (ev.target.id === "sheet-backdrop") closeSheet();
  });

  document.querySelectorAll(".nav-tab").forEach((tab) => {
    tab.addEventListener("click", () => {
      const target = tab.getAttribute("data-tab");
      state.activeTab = target;
      document.querySelectorAll(".nav-tab").forEach((t) => t.classList.toggle("active", t === tab));
      document.querySelectorAll(".tab-panel").forEach((p) => p.classList.toggle("active", p.id === `tab-${target}`));
    });
  });

  document.querySelectorAll("#gastos-rate-selector .chip").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.rateKind = btn.getAttribute("data-rate-kind");
      localStorage.setItem(LOCAL_RATE_KEY, state.rateKind);
      renderAll();
    });
  });

  document.querySelectorAll("#tareas-filter-row .chip").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.taskFilter = btn.getAttribute("data-task-filter");
      renderAll();
    });
  });

  document.querySelectorAll("#materiales-filter-row .chip").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.materialFilter = btn.getAttribute("data-mat-filter");
      renderAll();
    });
  });

  document.getElementById("hoy-add-task-btn").addEventListener("click", () => openTaskSheet());
  document.getElementById("hoy-add-expense-btn").addEventListener("click", () => openExpenseSheet());
  document.getElementById("gastos-add-btn").addEventListener("click", () => openExpenseSheet());
  document.getElementById("tareas-add-btn").addEventListener("click", () => openTaskSheet());
  document.getElementById("materiales-add-btn").addEventListener("click", () => openMaterialSheet());
  document.getElementById("materiales-reset-btn").addEventListener("click", () => resetAllMaterials().catch((e) => showToast(e.message)));
  document.getElementById("refresh-rates-btn").addEventListener("click", () => fetchExchangeRates(true));
  document.getElementById("account-btn").addEventListener("click", openAccountSheet);

  document.getElementById("quick-capture-form").addEventListener("submit", async (ev) => {
    ev.preventDefault();
    const input = document.getElementById("quick-capture-input");
    const parsed = parseQuickCapture(input.value);
    if (!parsed) return;
    try {
      if (parsed.type === "expense") {
        await createExpense(parsed);
        showToast(`Gasto guardado: ${parsed.title} (${formatMoney(parsed.amount, parsed.currency)})`);
      } else if (parsed.type === "material") {
        await createMaterial(parsed);
        showToast(`Material agregado: ${parsed.name}`);
      } else {
        await createTask(parsed);
        showToast(`Tarea creada: ${parsed.title}`);
      }
      input.value = "";
    } catch (err) {
      showToast("Error al guardar: " + err.message);
    }
  });
}

// ---------- Autenticación y arranque ----------
function mapAuthError(err) {
  const code = err?.code || "";
  if (code === "auth/unauthorized-domain") {
    return "Este dominio (tuti-prog.github.io) aún no está autorizado en Firebase Console → Authentication → Configuración → Dominios autorizados.";
  }
  if (code === "auth/invalid-api-key" || code === "auth/app-not-authorized") {
    return "La clave o appId Web de Firebase no coincide. Revisá docs/app/firebase-config.js.";
  }
  if (code === "auth/popup-closed-by-user") {
    return "Se canceló el inicio de sesión.";
  }
  return err?.message || "No se pudo iniciar sesión con Google.";
}

async function bootFirebase(config) {
  const app = initializeApp(config);
  state.auth = getAuth(app);
  state.db = getFirestore(app, FIRESTORE_DATABASE_ID);

  // Resolver posible redirect en iOS Safari PWA.
  getRedirectResult(state.auth).catch((err) => {
    const errBox = document.getElementById("auth-error");
    if (errBox && err?.code !== "auth/null-user") {
      errBox.textContent = mapAuthError(err);
      errBox.classList.remove("hidden");
    }
  });

  const signInBtn = document.getElementById("google-signin-btn");
  signInBtn.addEventListener("click", async () => {
    const errBox = document.getElementById("auth-error");
    errBox.classList.add("hidden");
    signInBtn.disabled = true;
    const provider = new GoogleAuthProvider();
    provider.setCustomParameters({ prompt: "select_account" });
    try {
      await signInWithPopup(state.auth, provider);
    } catch (err) {
      if (err?.code === "auth/popup-blocked" || err?.code === "auth/operation-not-supported-in-this-environment") {
        await signInWithRedirect(state.auth, provider);
        return;
      }
      errBox.textContent = mapAuthError(err);
      errBox.classList.remove("hidden");
    } finally {
      signInBtn.disabled = false;
    }
  });

  onAuthStateChanged(state.auth, (user) => {
    state.user = user;
    if (user) {
      document.getElementById("user-email-label").textContent = user.email || "Sincronizado";
      showView("view-app");
      startListeners(user.uid);
      fetchExchangeRates(false);
    } else {
      clearListeners();
      showView("view-auth");
    }
  });
}

function showSetupView(config) {
  const appIdInput = document.getElementById("setup-app-id");
  const apiKeyInput = document.getElementById("setup-api-key");
  const setupErr = document.getElementById("setup-error");
  apiKeyInput.value = config.apiKey || "";
  showView("view-setup");

  document.getElementById("setup-form").addEventListener("submit", (ev) => {
    ev.preventDefault();
    const appId = appIdInput.value.trim();
    const apiKey = apiKeyInput.value.trim();
    if (!isValidWebAppId(appId)) {
      setupErr.textContent = "Ingresá un appId Web válido (formato 1:495086430801:web:...).";
      setupErr.classList.remove("hidden");
      return;
    }
    const override = { appId };
    if (apiKey) override.apiKey = apiKey;
    localStorage.setItem(LOCAL_CONFIG_KEY, JSON.stringify(override));
    window.location.reload();
  });
}

function registerServiceWorker() {
  if ("serviceWorker" in navigator) {
    navigator.serviceWorker.register("./sw.js").catch(() => {});
  }
}

bindUiEvents();
registerServiceWorker();

const activeConfig = getEffectiveFirebaseConfig();
if (!isValidWebAppId(activeConfig.appId)) {
  showSetupView(activeConfig);
} else {
  bootFirebase(activeConfig).catch((err) => {
    const setupErr = document.getElementById("setup-error");
    setupErr.textContent = "No se pudo iniciar Firebase: " + (err?.message || err);
    setupErr.classList.remove("hidden");
    showSetupView(activeConfig);
  });
}
