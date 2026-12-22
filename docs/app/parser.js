// Parser local en español para captura rápida (gastos, eventos de calendario, tareas y materiales).
const EXPENSE_KEYWORDS = /(?:^|[\s,.;])(gast[eé]|pagu[eé]|compr[eé]|abon[eé]|transfer[ií]|cobraron|sali[oó]|cost[oó])(?=$|[\s,.;:!?])/i;
const EVENT_KEYWORDS = /(?:^|[\s,.;])(reuni[oó]n|turno|cita|dentista|m[eé]dico|doctor|call|llamada|clase|examen|parcial|entrevista|cena con|almuerzo con|cumple|evento|agendar|agenda|reserv[ae])(?=$|[\s,.;:!?])/i;
const MATERIAL_KEYWORDS = /(?:^|[\s,.;])(llevar|empacar|guardar en la mochila|no olvidar|agarrar|material|mochila)(?=$|[\s,.;:!?])/i;
const USD_KEYWORDS = /(?:^|[\s,.;\d])(usd|u\$s|u\$d|d[oó]lares?|dolares?|verdes?|us\$)(?=$|[\s,.;:!?])/i;
const LUCAS_KEYWORDS = /(?:^|[\s,.;\d])(lucas?|mil)(?=$|[\s,.;:!?])/i;

function inferExpenseCategory(text) {
  const t = text.toLowerCase();
  if (/(almuerzo|cena|desayuno|caf[eé]|comida|pizza|burger|hamburguesa|super|verduler|panader|restaurante|delivery|rappi|pedidos|birra|bebida|merienda|asado)/.test(t)) return "COMIDA";
  if (/(uber|cabify|didi|taxi|remis|bondi|colectivo|subte|tren|sube|nafta|combustible|estacionamiento|peaje|vuelo|pasaje)/.test(t)) return "TRANSPORTE";
  if (/(luz|gas|agua|internet|wifi|alquiler|expensas|celular|plan|netflix|spotify|youtube|suscripci|seguro|impuesto|abono|factura)/.test(t)) return "SERVICIOS";
  if (/(farmacia|medico|m[eé]dico|dentista|consulta|remedio|pastilla|obra social|prepaga|gym|gimnasio|cl[ií]nica|salud)/.test(t)) return "SALUD";
  if (/(cine|teatro|juego|steam|play|recital|entrada|salida|bar|boliche|fiesta|viaje|hotel|ocio|libro)/.test(t)) return "OCIO";
  if (/(ropa|zapatilla|remera|pantal[oó]n|auricular|celular|mouse|teclado|mercado libre|regalo|compra|electro)/.test(t)) return "COMPRAS";
  return "OTROS";
}

function inferPriority(text) {
  const t = text.toLowerCase();
  if (/(urgente|importante|prioridad alta|ya|hoy mismo|clave)/.test(t)) return "HIGH";
  if (/(despu[eé]s|cuando pueda|sin apuro|baja)/.test(t)) return "LOW";
  return "MEDIUM";
}

function inferRoutineGroup(text) {
  const t = text.toLowerCase();
  if (/(trabajo|oficina|facu|facultad|uni|notebook|laptop|carpeta|cuaderno|clase)/.test(t)) return "TRABAJO";
  if (/(salida|viaje|boliche|fiesta|cena|playa|gimnasio|gym|parque)/.test(t)) return "SALIDA";
  return "DIARIO";
}

function parseAmount(rawNumber, hasLucas) {
  let normalized = rawNumber.trim();
  if (normalized.includes(".") && normalized.includes(",")) {
    normalized = normalized.replace(/\./g, "").replace(",", ".");
  } else if (/^\d{1,3}(\.\d{3})+$/.test(normalized)) {
    normalized = normalized.replace(/\./g, "");
  } else if (normalized.includes(",")) {
    const parts = normalized.split(",");
    if (parts[1].length <= 2) {
      normalized = parts[0] + "." + parts[1];
    } else {
      normalized = normalized.replace(/,/g, "");
    }
  }
  const value = Number.parseFloat(normalized);
  if (!Number.isFinite(value) || value <= 0) return 0;
  return hasLucas && value < 1000 ? value * 1000 : value;
}

function parseEventTime(input) {
  const timeMatch = input.match(/(?:a las\s+|alas\s+)?(\d{1,2})(?::(\d{2}))?\s*(am|pm|hs|h)?(?=$|[\s,.;:!?])/i);
  const now = new Date();
  const baseDate = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 0, 0, 0, 0);

  if (/\bpasado\s+mañana\b/i.test(input)) {
    baseDate.setDate(baseDate.getDate() + 2);
  } else if (/\bmañana\b/i.test(input)) {
    baseDate.setDate(baseDate.getDate() + 1);
  }

  let hasExplicitTime = false;
  let hour = 10;
  let minute = 0;

  if (timeMatch) {
    const hRaw = Number(timeMatch[1]);
    const mRaw = Number(timeMatch[2] || 0);
    const suffix = (timeMatch[3] || "").toLowerCase();
    const mentionsATime = Boolean(suffix) || Boolean(timeMatch[2]) || /\ba las\b/i.test(timeMatch[0]);
    if (mentionsATime && hRaw >= 0 && hRaw <= 23 && mRaw >= 0 && mRaw <= 59) {
      hasExplicitTime = true;
      hour = hRaw;
      minute = mRaw;
      if (suffix === "pm" && hour < 12) hour += 12;
      if (suffix === "am" && hour === 12) hour = 0;
    }
  }

  baseDate.setHours(hour, minute, 0, 0);
  return {
    startEpochMillis: baseDate.getTime(),
    endEpochMillis: baseDate.getTime() + 3_600_000,
    hasExplicitTime,
    matchedTime: hasExplicitTime && timeMatch ? timeMatch[0] : "",
  };
}

function capitalize(str) {
  const s = str.trim();
  if (!s) return "";
  return s.charAt(0).toUpperCase() + s.slice(1);
}

export function parseQuickCapture(rawInput) {
  const input = (rawInput || "").trim();
  if (!input) return null;

  // 1) Evento de calendario si menciona palabra clave de cita/evento o una hora explícita sin palabra de gasto
  const timeInfo = parseEventTime(input);
  const looksLikeExpenseSignal = EXPENSE_KEYWORDS.test(input) || USD_KEYWORDS.test(input) || LUCAS_KEYWORDS.test(input) || /\$/.test(input);

  if (!looksLikeExpenseSignal && (EVENT_KEYWORDS.test(input) || (timeInfo.hasExplicitTime && /(?:hoy|mañana|pasado mañana)/i.test(input)))) {
    let summary = input;
    if (timeInfo.matchedTime) summary = summary.replace(timeInfo.matchedTime, " ");
    summary = summary
      .replace(/(?:^|[\s,.;])(agendar|agenda|evento|pasado mañana|mañana|hoy|a las)(?=$|[\s,.;:!?])/gi, " ")
      .replace(/\s+/g, " ")
      .trim();
    if (!summary) summary = input;
    return {
      type: "event",
      summary: capitalize(summary).slice(0, 120),
      description: input.slice(0, 300),
      location: "",
      startEpochMillis: timeInfo.startEpochMillis,
      endEpochMillis: timeInfo.endEpochMillis,
    };
  }

  // 2) Gasto
  const amountMatch = input.match(/(?:us\$|u\$s|u\$d|\$)?\s*(\d{1,3}(?:[.,]\d{3})+|\d+(?:[.,]\d{1,2})?)\s*(?:lucas?|mil|usd|u\$s|d[oó]lares?|dolares?|pesos?|ars|verdes?)?/i);
  const looksLikeExpense = Boolean(amountMatch) && looksLikeExpenseSignal;

  if (looksLikeExpense && amountMatch) {
    const hasUsd = USD_KEYWORDS.test(input);
    const hasLucas = !hasUsd && LUCAS_KEYWORDS.test(amountMatch[0]);
    const amount = parseAmount(amountMatch[1], hasLucas);
    if (amount > 0 && amount <= 1_000_000_000) {
      let title = input
        .replace(amountMatch[0], " ")
        .replace(/(?:^|\s)(gast[eé]|pagu[eé]|compr[eé]|abon[eé]|transfer[ií]|cobraron|sali[oó]|cost[oó])(?=\s|$)/gi, " ")
        .replace(/(?:^|\s)(en|de|por|el|la|los|las|un|una|pesos?|ars|usd|d[oó]lares?|dolares?|verdes?|lucas?|mil)(?=\s|$)/gi, " ")
        .replace(/[^\p{L}\p{N}\s-]/gu, " ")
        .replace(/\s+/g, " ")
        .trim();
      if (!title) title = "Gasto rápido";
      return {
        type: "expense",
        title: capitalize(title).slice(0, 120),
        amount,
        currency: hasUsd ? "USD" : "ARS",
        category: inferExpenseCategory(input),
        occurredAtMillis: Date.now(),
        note: input.slice(0, 300),
      };
    }
  }

  // 3) Material diario
  if (MATERIAL_KEYWORDS.test(input)) {
    let name = input
      .replace(/(?:^|[\s,.;])(tengo que|acordarme de|no olvidar|no olvidarme de|llevar|empacar|guardar en la mochila|agarrar|material:?|mochila:?)(?=$|[\s,.;:!?])/gi, " ")
      .replace(/^\s*(el|la|los|las|un|una)\s+/i, "")
      .replace(/\s+/g, " ")
      .trim();
    if (!name) name = input;
    return {
      type: "material",
      name: capitalize(name).slice(0, 120),
      category: inferRoutineGroup(input) === "TRABAJO" ? "Trabajo" : "Esenciales",
      routineGroup: inferRoutineGroup(input),
      essential: true,
    };
  }

  // 4) Tarea pendiente por defecto
  let dueAtMillis = 0;
  const now = new Date();
  if (/\bpasado\s+mañana\b/i.test(input)) {
    dueAtMillis = new Date(now.getFullYear(), now.getMonth(), now.getDate() + 2, 10, 0, 0, 0).getTime();
  } else if (/\bmañana\b/i.test(input)) {
    dueAtMillis = new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1, 10, 0, 0, 0).getTime();
  } else if (/\bhoy\b/i.test(input)) {
    dueAtMillis = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 18, 0, 0, 0).getTime();
  }

  const cleanTitle = input
    .replace(/^(recordar|tarea:?|pendiente:?|hacer)\s+/i, "")
    .trim();

  return {
    type: "task",
    title: capitalize(cleanTitle || input).slice(0, 160),
    notes: "",
    priority: inferPriority(input),
    dueAtMillis,
  };
}
