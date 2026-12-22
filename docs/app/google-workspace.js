// Clientes REST ligeros para Google Calendar, Google Tasks y Google Sheets desde el navegador.

export const WORKSPACE_SCOPES = {
  CALENDAR: "https://www.googleapis.com/auth/calendar",
  TASKS: "https://www.googleapis.com/auth/tasks",
  SHEETS: "https://www.googleapis.com/auth/spreadsheets",
};

const TOKEN_STORAGE_KEY = "pulso_web_google_workspace_token";
const SHEET_URL_KEY = "pulso_web_sheet_url";

export function loadStoredWorkspaceToken() {
  try {
    const raw = sessionStorage.getItem(TOKEN_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw);
    if (!parsed?.token || !parsed?.expiresAt || Date.now() >= parsed.expiresAt) {
      sessionStorage.removeItem(TOKEN_STORAGE_KEY);
      return null;
    }
    return parsed;
  } catch {
    return null;
  }
}

export function saveWorkspaceToken(token, scopes = [], ttlMinutes = 55) {
  const payload = {
    token,
    scopes,
    expiresAt: Date.now() + ttlMinutes * 60 * 1000,
  };
  try {
    sessionStorage.setItem(TOKEN_STORAGE_KEY, JSON.stringify(payload));
  } catch {
    // ignore storage errors
  }
  return payload;
}

export function clearWorkspaceToken() {
  try {
    sessionStorage.removeItem(TOKEN_STORAGE_KEY);
  } catch {
    // ignore
  }
}

export function getSavedSheetUrl() {
  try {
    return localStorage.getItem(SHEET_URL_KEY) || "";
  } catch {
    return "";
  }
}

export function saveSheetUrl(url) {
  try {
    if (url) localStorage.setItem(SHEET_URL_KEY, url);
  } catch {
    // ignore
  }
}

async function googleFetch(url, token, options = {}) {
  const res = await fetch(url, {
    ...options,
    headers: {
      Authorization: `Bearer ${token}`,
      "Content-Type": "application/json",
      ...(options.headers || {}),
    },
  });

  if (res.status === 204) return null;

  let json = null;
  try {
    json = await res.json();
  } catch {
    json = null;
  }

  if (!res.ok) {
    const msg = json?.error?.message || `Error HTTP ${res.status} en Google API`;
    const err = new Error(msg);
    err.status = res.status;
    err.reason = json?.error?.errors?.[0]?.reason || "";
    throw err;
  }
  return json;
}

// ---------- Google Calendar v3 ----------
export async function listCalendarEvents(token, timeMinIso, timeMaxIso) {
  const params = new URLSearchParams({
    singleEvents: "true",
    orderBy: "startTime",
    timeMin: timeMinIso,
    timeMax: timeMaxIso,
    maxResults: "100",
  });
  const data = await googleFetch(
    `https://www.googleapis.com/calendar/v3/calendars/primary/events?${params.toString()}`,
    token
  );
  const items = Array.isArray(data?.items) ? data.items : [];
  return items
    .filter((ev) => ev.status !== "cancelled")
    .map((ev) => {
      const allDay = Boolean(ev.start?.date && !ev.start?.dateTime);
      const startMs = parseGoogleEventDate(ev.start, false);
      const endMs = parseGoogleEventDate(ev.end, allDay);
      return {
        id: ev.id,
        summary: ev.summary || "(Sin título)",
        description: ev.description || "",
        location: ev.location || "",
        startEpochMillis: startMs,
        endEpochMillis: endMs > startMs ? endMs : startMs + (allDay ? 86_400_000 : 3_600_000),
        allDay,
        htmlLink: ev.htmlLink || "",
      };
    });
}

function parseGoogleEventDate(obj, isEndAllDay) {
  if (!obj) return 0;
  if (obj.dateTime) return Date.parse(obj.dateTime) || 0;
  if (obj.date) {
    const [y, m, d] = obj.date.split("-").map(Number);
    const local = new Date(y, (m || 1) - 1, d || 1, 0, 0, 0, 0);
    return isEndAllDay ? local.getTime() : local.getTime();
  }
  return 0;
}

export async function createCalendarEvent(token, { summary, description = "", location = "", startEpochMillis, endEpochMillis }) {
  const body = {
    summary: String(summary || "").trim(),
    description: String(description || "").trim(),
    location: String(location || "").trim(),
    start: { dateTime: new Date(startEpochMillis).toISOString() },
    end: { dateTime: new Date(endEpochMillis).toISOString() },
  };
  return googleFetch("https://www.googleapis.com/calendar/v3/calendars/primary/events", token, {
    method: "POST",
    body: JSON.stringify(body),
  });
}

export async function updateCalendarEvent(token, eventId, { summary, description = "", location = "", startEpochMillis, endEpochMillis }) {
  const body = {
    summary: String(summary || "").trim(),
    description: String(description || "").trim(),
    location: String(location || "").trim(),
    start: { dateTime: new Date(startEpochMillis).toISOString() },
    end: { dateTime: new Date(endEpochMillis).toISOString() },
  };
  return googleFetch(
    `https://www.googleapis.com/calendar/v3/calendars/primary/events/${encodeURIComponent(eventId)}`,
    token,
    { method: "PATCH", body: JSON.stringify(body) }
  );
}

export async function deleteCalendarEvent(token, eventId) {
  return googleFetch(
    `https://www.googleapis.com/calendar/v3/calendars/primary/events/${encodeURIComponent(eventId)}`,
    token,
    { method: "DELETE" }
  );
}

// ---------- Google Tasks v1 ----------
export async function listGoogleTasks(token) {
  const data = await googleFetch(
    "https://tasks.googleapis.com/tasks/v1/lists/@default/tasks?showCompleted=false&maxResults=100",
    token
  );
  return Array.isArray(data?.items) ? data.items.filter((t) => (t.title || "").trim().length > 0) : [];
}

export async function createGoogleTask(token, { title, notes = "", dueAtMillis = 0 }) {
  const body = { title: String(title || "").trim() };
  if (notes) body.notes = String(notes).trim();
  if (dueAtMillis > 0) body.due = new Date(dueAtMillis).toISOString();
  return googleFetch("https://tasks.googleapis.com/tasks/v1/lists/@default/tasks", token, {
    method: "POST",
    body: JSON.stringify(body),
  });
}

// ---------- Google Sheets v4 ----------
export async function exportToGoogleSheets(token, { expenses, tasks, usdToArsRate, rateLabel }) {
  const today = new Date().toLocaleDateString("es-AR");
  const createResp = await googleFetch("https://sheets.googleapis.com/v4/spreadsheets", token, {
    method: "POST",
    body: JSON.stringify({
      properties: { title: `Pulso · Gastos y Tareas (${today})` },
      sheets: [
        { properties: { title: "Gastos" } },
        { properties: { title: "Tareas" } },
      ],
    }),
  });

  const spreadsheetId = createResp?.spreadsheetId;
  const spreadsheetUrl = createResp?.spreadsheetUrl || "";
  if (!spreadsheetId) throw new Error("Google Sheets no devolvió un ID de hoja.");

  const expenseRows = [
    ["Fecha", "Concepto", "Categoría", "Monto", "Moneda", `Equivalente ARS (${rateLabel})`, "Nota"],
    ...expenses.map((e) => {
      const equiv = e.currency === "USD"
        ? (usdToArsRate > 0 ? Math.round(Number(e.amount) * usdToArsRate) : "")
        : Number(e.amount);
      return [
        new Date(Number(e.occurredAtMillis) || Date.now()).toLocaleDateString("es-AR"),
        e.title || "",
        e.category || "OTROS",
        Number(e.amount) || 0,
        e.currency || "ARS",
        equiv,
        e.note || "",
      ];
    }),
  ];

  const taskRows = [
    ["Título", "Prioridad", "Estado", "Fecha límite", "Notas"],
    ...tasks.map((t) => [
      t.title || "",
      t.priority || "MEDIUM",
      t.completed ? "Completada" : "Pendiente",
      t.dueAtMillis > 0 ? new Date(t.dueAtMillis).toLocaleDateString("es-AR") : "",
      t.notes || "",
    ]),
  ];

  await googleFetch(
    `https://sheets.googleapis.com/v4/spreadsheets/${encodeURIComponent(spreadsheetId)}/values:batchUpdate`,
    token,
    {
      method: "POST",
      body: JSON.stringify({
        valueInputOption: "USER_ENTERED",
        data: [
          { range: "Gastos!A1", values: expenseRows },
          { range: "Tareas!A1", values: taskRows },
        ],
      }),
    }
  );

  saveSheetUrl(spreadsheetUrl);
  return { spreadsheetId, spreadsheetUrl };
}
