package com.example.data.pc

import android.util.Log
import com.example.model.CalendarEventItem
import com.example.model.CurrencyCode
import com.example.model.DailyMaterial
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.model.RoutineGroup
import com.example.model.TaskItem
import com.example.model.TaskPriority
import com.example.model.computeExpenseTotalsInArs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

private const val TAG = "PulsoLocalPcServer"

data class PcWebServerState(
    val running: Boolean = false,
    val url: String = "",
    val pin: String = "",
    val error: String? = null,
)

data class PcSnapshotPayload(
    val userDisplayName: String,
    val primaryCurrency: CurrencyCode,
    val usdToArsRate: Double = 0.0,
    val expenses: List<Expense>,
    val tasks: List<TaskItem>,
    val materials: List<DailyMaterial>,
    val events: List<CalendarEventItem>,
)

interface PcServerBridge {
    fun getSnapshot(): PcSnapshotPayload
    fun onCapture(text: String)
    fun onAddExpense(title: String, amount: Double, currency: CurrencyCode, category: ExpenseCategory, note: String)
    fun onDeleteExpense(expenseId: String)
    fun onAddTask(title: String, notes: String, priority: TaskPriority)
    fun onToggleTask(task: TaskItem)
    fun onDeleteTask(taskId: String)
    fun onAddMaterial(name: String, category: String, routineGroup: RoutineGroup)
    fun onToggleMaterial(material: DailyMaterial)
}

class PulsoLocalPcServer(
    private val scope: CoroutineScope,
    private val bridge: PcServerBridge,
) {
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var currentPin: String = ""

    fun start(onState: (PcWebServerState) -> Unit) {
        stop()
        val ip = findLanIpv4Address()
        if (ip == null) {
            onState(
                PcWebServerState(
                    running = false,
                    error = "Conéctate a la misma red Wi-Fi que tu PC para iniciar el panel web local.",
                ),
            )
            return
        }

        currentPin = Random.nextInt(1000, 10000).toString()

        acceptJob = scope.launch(Dispatchers.IO) {
            try {
                val socket = try {
                    ServerSocket(8765)
                } catch (_: Exception) {
                    ServerSocket(0)
                }
                serverSocket = socket
                val url = "http://$ip:${socket.localPort}"
                onState(PcWebServerState(running = true, url = url, pin = currentPin))

                while (isActive && !socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (_: Exception) {
                        break
                    }
                    launch(Dispatchers.IO) {
                        handleClient(client)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Local PC server error", e)
                onState(PcWebServerState(running = false, error = e.localizedMessage ?: "Error en servidor local."))
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        currentPin = ""
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 6000
            val input = BufferedInputStream(s.getInputStream())
            val rawHeaderBytes = readHeaders(input) ?: return
            val headerText = rawHeaderBytes.toString(Charsets.UTF_8)
            val lines = headerText.split("\r\n")
            val requestLine = lines.firstOrNull() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return

            val method = parts[0].uppercase(Locale.US)
            val fullTarget = parts[1]
            val path = fullTarget.substringBefore("?")
            val query = fullTarget.substringAfter("?", "")

            val headers = mutableMapOf<String, String>()
            lines.drop(1).forEach { line ->
                val idx = line.indexOf(":")
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase(Locale.US)] =
                        line.substring(idx + 1).trim()
                }
            }

            val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 65536) ?: 0
            val bodyBytes = if (contentLength > 0) readExactBytes(input, contentLength) else ByteArray(0)
            val bodyStr = bodyBytes.toString(Charsets.UTF_8)

            if (method == "OPTIONS") {
                sendResponse(s, 204, "text/plain; charset=utf-8", "")
                return
            }

            if (path == "/" || path == "/index.html") {
                sendResponse(s, 200, "text/html; charset=utf-8", buildDashboardHtml())
                return
            }

            val pinHeader = headers["x-pulso-pin"].orEmpty()
            val pinQuery = extractQueryParam(query, "pin").orEmpty()
            if (currentPin.isEmpty() || (pinHeader != currentPin && pinQuery != currentPin)) {
                sendJson(s, 401, JSONObject().put("error", "PIN incorrecto o expirado."))
                return
            }

            when {
                method == "GET" && path == "/api/state" -> {
                    sendJson(s, 200, buildStateJson(bridge.getSnapshot()))
                }
                method == "POST" && path == "/api/capture" -> {
                    val json = runCatching { JSONObject(bodyStr) }.getOrNull()
                    val text = json?.optString("text", "")?.trim().orEmpty()
                    if (text.isEmpty()) {
                        sendJson(s, 400, JSONObject().put("error", "Texto vacío"))
                    } else {
                        bridge.onCapture(text)
                        sendJson(s, 200, JSONObject().put("ok", true))
                    }
                }
                method == "POST" && path == "/api/expense" -> {
                    val json = runCatching { JSONObject(bodyStr) }.getOrNull()
                    val title = json?.optString("title", "")?.trim().orEmpty()
                    val amount = json?.optDouble("amount", 0.0) ?: 0.0
                    val currency = CurrencyCode.fromRaw(json?.optString("currency", "ARS"))
                    val category = ExpenseCategory.fromRaw(json?.optString("category", "OTROS"))
                    val note = json?.optString("note", "")?.trim().orEmpty()
                    if (title.isEmpty() || amount <= 0.0) {
                        sendJson(s, 400, JSONObject().put("error", "Datos de gasto inválidos"))
                    } else {
                        bridge.onAddExpense(title, amount, currency, category, note)
                        sendJson(s, 200, JSONObject().put("ok", true))
                    }
                }
                method == "POST" && path == "/api/expense/delete" -> {
                    val json = runCatching { JSONObject(bodyStr) }.getOrNull()
                    val id = json?.optString("id", "")?.trim().orEmpty()
                    if (id.isNotEmpty()) bridge.onDeleteExpense(id)
                    sendJson(s, 200, JSONObject().put("ok", true))
                }
                method == "POST" && path == "/api/task" -> {
                    val json = runCatching { JSONObject(bodyStr) }.getOrNull()
                    val title = json?.optString("title", "")?.trim().orEmpty()
                    val notes = json?.optString("notes", "")?.trim().orEmpty()
                    val priority = TaskPriority.fromRaw(json?.optString("priority", "MEDIUM"))
                    if (title.isEmpty()) {
                        sendJson(s, 400, JSONObject().put("error", "Título vacío"))
                    } else {
                        bridge.onAddTask(title, notes, priority)
                        sendJson(s, 200, JSONObject().put("ok", true))
                    }
                }
                method == "POST" && path == "/api/task/toggle" -> {
                    val json = runCatching { JSONObject(bodyStr) }.getOrNull()
                    val id = json?.optString("id", "")?.trim().orEmpty()
                    val task = bridge.getSnapshot().tasks.firstOrNull { it.id == id }
                    if (task != null) bridge.onToggleTask(task)
                    sendJson(s, 200, JSONObject().put("ok", true))
                }
                method == "POST" && path == "/api/task/delete" -> {
                    val json = runCatching { JSONObject(bodyStr) }.getOrNull()
                    val id = json?.optString("id", "")?.trim().orEmpty()
                    if (id.isNotEmpty()) bridge.onDeleteTask(id)
                    sendJson(s, 200, JSONObject().put("ok", true))
                }
                method == "POST" && path == "/api/material" -> {
                    val json = runCatching { JSONObject(bodyStr) }.getOrNull()
                    val name = json?.optString("name", "")?.trim().orEmpty()
                    val category = json?.optString("category", "Esenciales")?.trim().orEmpty()
                    val group = RoutineGroup.fromRaw(json?.optString("routineGroup", "DIARIO"))
                    if (name.isEmpty()) {
                        sendJson(s, 400, JSONObject().put("error", "Nombre vacío"))
                    } else {
                        bridge.onAddMaterial(name, category.ifEmpty { "Esenciales" }, group)
                        sendJson(s, 200, JSONObject().put("ok", true))
                    }
                }
                method == "POST" && path == "/api/material/toggle" -> {
                    val json = runCatching { JSONObject(bodyStr) }.getOrNull()
                    val id = json?.optString("id", "")?.trim().orEmpty()
                    val mat = bridge.getSnapshot().materials.firstOrNull { it.id == id }
                    if (mat != null) bridge.onToggleMaterial(mat)
                    sendJson(s, 200, JSONObject().put("ok", true))
                }
                else -> sendJson(s, 404, JSONObject().put("error", "Ruta no encontrada"))
            }
        }
    }

    private fun buildStateJson(snap: PcSnapshotPayload): JSONObject {
        val dateFmt = SimpleDateFormat("dd/MM HH:mm", Locale("es", "AR"))
        val expensesArr = JSONArray()
        snap.expenses.forEach { e ->
            expensesArr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("title", e.title)
                    .put("amount", e.amount)
                    .put("currency", e.currency)
                    .put("category", e.categoryEnum.label)
                    .put("date", dateFmt.format(Date(e.occurredAtMillis))),
            )
        }
        val tasksArr = JSONArray()
        snap.tasks.forEach { t ->
            tasksArr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("title", t.title)
                    .put("notes", t.notes)
                    .put("priority", t.priorityEnum.label)
                    .put("completed", t.completed),
            )
        }
        val matsArr = JSONArray()
        snap.materials.forEach { m ->
            matsArr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("name", m.name)
                    .put("group", m.routineGroupEnum.label)
                    .put("packed", m.packed),
            )
        }
        val eventsArr = JSONArray()
        snap.events.take(20).forEach { ev ->
            eventsArr.put(
                JSONObject()
                    .put("id", ev.id)
                    .put("summary", ev.summary)
                    .put("location", ev.location)
                    .put("time", dateFmt.format(Date(ev.startEpochMillis))),
            )
        }
        val arsTotals = computeExpenseTotalsInArs(snap.expenses, snap.usdToArsRate)
        return JSONObject()
            .put("user", snap.userDisplayName)
            .put("primaryCurrency", snap.primaryCurrency.code)
            .put("usdToArsRate", snap.usdToArsRate)
            .put("totalExpensesArs", arsTotals.combinedTotalInArs)
            .put("hasUnconvertedUsd", arsTotals.hasUnconvertedUsd)
            .put("expenses", expensesArr)
            .put("tasks", tasksArr)
            .put("materials", matsArr)
            .put("events", eventsArr)
    }

    private fun readHeaders(input: BufferedInputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        var state = 0
        while (out.size() < 16384) {
            val b = input.read()
            if (b == -1) return null
            out.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> return out.toByteArray()
                b == '\r'.code -> 1
                else -> 0
            }
        }
        return out.toByteArray()
    }

    private fun readExactBytes(input: BufferedInputStream, len: Int): ByteArray {
        val buf = ByteArray(len)
        var read = 0
        while (read < len) {
            val count = input.read(buf, read, len - read)
            if (count <= 0) break
            read += count
        }
        return if (read == len) buf else buf.copyOf(read)
    }

    private fun extractQueryParam(query: String, key: String): String? {
        if (query.isBlank()) return null
        return query.split("&")
            .mapNotNull {
                val idx = it.indexOf("=")
                if (idx > 0) it.substring(0, idx) to it.substring(idx + 1) else null
            }
            .firstOrNull { it.first == key }?.second
    }

    private fun sendJson(socket: Socket, code: Int, json: JSONObject) {
        sendResponse(socket, code, "application/json; charset=utf-8", json.toString())
    }

    private fun sendResponse(socket: Socket, code: Int, contentType: String, body: String) {
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        val statusText = when (code) {
            200 -> "OK"
            204 -> "No Content"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            else -> "Not Found"
        }
        val headers = buildString {
            append("HTTP/1.1 $code $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = socket.getOutputStream()
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.write(bodyBytes)
        out.flush()
    }

    private fun findLanIpv4Address(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val candidates = interfaces
                .filter { it.isUp && !it.isLoopback }
                .flatMap { iface ->
                    iface.inetAddresses.toList()
                        .filterIsInstance<Inet4Address>()
                        .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                        .map { iface.name to it.hostAddress.orEmpty() }
                }
            candidates.firstOrNull { it.first.startsWith("wlan") }?.second
                ?: candidates.firstOrNull { it.second.startsWith("192.168.") || it.second.startsWith("10.") }?.second
                ?: candidates.firstOrNull()?.second
        } catch (e: Exception) {
            Log.w(TAG, "Failed getting LAN IP", e)
            null
        }
    }

    private fun buildDashboardHtml(): String = """
<!doctype html>
<html lang="es">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>Pulso · Panel PC</title>
<style>
  :root{--bg:#07090D;--card:#10141D;--card2:#171D2A;--border:#273145;--em:#2EE59D;--sky:#64B5F6;--amb:#FFB74D;--err:#FF6B6B;--txt:#F0F4FA;--mut:#97A3B8;}
  *{box-sizing:border-box;font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif}
  body{margin:0;background:var(--bg);color:var(--txt);padding:20px;max-width:1120px;margin:0 auto;}
  h1{margin:0;font-size:24px;display:flex;align-items:center;gap:10px}
  .badge{font-size:12px;background:#0A3826;color:var(--em);padding:4px 10px;border-radius:999px;border:1px solid rgba(46,229,157,.4)}
  .sub{color:var(--mut);font-size:14px;margin-top:4px}
  .card{background:var(--card);border:1px solid var(--border);border-radius:16px;padding:16px;margin-top:16px}
  .grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(310px,1fr));gap:16px;margin-top:16px}
  input,select{background:var(--card2);color:var(--txt);border:1px solid var(--border);border-radius:10px;padding:10px 12px;font-size:14px;width:100%}
  button{background:var(--em);color:#07090D;border:0;border-radius:10px;padding:10px 14px;font-weight:700;cursor:pointer;font-size:14px}
  button.sec{background:var(--card2);color:var(--sky);border:1px solid var(--border)}
  button.del{background:transparent;color:var(--err);padding:4px 8px;font-size:12px}
  .row{display:flex;gap:8px;align-items:center}
  .item{display:flex;justify-content:space-between;align-items:center;padding:10px 0;border-bottom:1px solid var(--border);gap:8px}
  .item:last-child{border-bottom:0}
  .done{text-decoration:line-through;color:var(--mut)}
  .title-sm{font-weight:700;margin-bottom:10px;display:flex;justify-content:space-between;align-items:center}
  #pinBox{max-width:380px;margin:70px auto;text-align:center}
  .hidden{display:none}
</style>
</head>
<body>
<div id="pinBox" class="card">
  <h2>Pulso · Gestión desde PC</h2>
  <p class="sub">Ingresa el PIN de 4 dígitos que ves en tu Samsung S24 FE.</p>
  <div class="row" style="margin-top:14px">
    <input id="pinInput" type="password" maxlength="4" placeholder="PIN (4 dígitos)"/>
    <button onclick="unlock()">Entrar</button>
  </div>
  <p id="pinErr" style="color:var(--err);font-size:13px"></p>
</div>

<div id="app" class="hidden">
  <div class="row" style="justify-content:space-between;flex-wrap:wrap">
    <div>
      <h1>Pulso <span class="badge">PC Conectado</span></h1>
      <div id="userLbl" class="sub">Sincronizando en vivo con tu teléfono...</div>
    </div>
    <button class="sec" onclick="refresh()">Actualizar ahora</button>
  </div>

  <div class="card">
    <div class="title-sm">Captura rápida inteligente (IA)</div>
    <div class="row">
      <input id="capTxt" placeholder="Ej: Gasté 14000 en supermercado, mañana 16hs médico, llevar cargador"/>
      <button onclick="sendCapture()">Anotar</button>
    </div>
  </div>

  <div class="grid">
    <div class="card">
      <div class="title-sm" style="color:var(--em)">Gastos recientes <span id="expTotalArs" class="badge"></span></div>
      <div class="row" style="margin-bottom:10px">
        <input id="expTitle" placeholder="Concepto"/>
        <input id="expAmt" type="number" placeholder="Monto" style="max-width:110px"/>
        <select id="expCur" style="max-width:85px"><option>ARS</option><option>USD</option></select>
        <button onclick="addExpense()">+</button>
      </div>
      <div id="expList"></div>
    </div>

    <div class="card">
      <div class="title-sm" style="color:var(--sky)">Tareas pendientes</div>
      <div class="row" style="margin-bottom:10px">
        <input id="taskTitle" placeholder="Nueva tarea..."/>
        <button onclick="addTask()">+</button>
      </div>
      <div id="taskList"></div>
    </div>

    <div class="card">
      <div class="title-sm" style="color:var(--amb)">Materiales del día</div>
      <div class="row" style="margin-bottom:10px">
        <input id="matName" placeholder="Ej: Cargador, llaves..."/>
        <button onclick="addMaterial()">+</button>
      </div>
      <div id="matList"></div>
    </div>

    <div class="card">
      <div class="title-sm" style="color:var(--sky)">Agenda Google Calendar</div>
      <div id="evList"></div>
    </div>
  </div>
</div>

<script>
let pin = sessionStorage.getItem('pulso_pin') || '';
if (pin) unlock(true);

async function api(path, method='GET', body=null) {
  const opts = { method, headers: { 'X-Pulso-Pin': pin, 'Content-Type': 'application/json' } };
  if (body) opts.body = JSON.stringify(body);
  const res = await fetch(path, opts);
  if (res.status === 401) throw new Error('401');
  return res.json();
}

async function unlock(silent=false) {
  if (!silent) pin = document.getElementById('pinInput').value.trim();
  try {
    const data = await api('/api/state');
    sessionStorage.setItem('pulso_pin', pin);
    document.getElementById('pinBox').classList.add('hidden');
    document.getElementById('app').classList.remove('hidden');
    render(data);
  } catch (e) {
    sessionStorage.removeItem('pulso_pin');
    if (!silent) document.getElementById('pinErr').innerText = 'PIN incorrecto. Verifica tu teléfono.';
  }
}

async function refresh() {
  try { render(await api('/api/state')); } catch (e) {}
}

function esc(s){return String(s||'').replace(/[&<>"']/g,m=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[m]));}

function render(d) {
  document.getElementById('userLbl').innerText = d.user + ' · Total gastos en pesos (ARS)';
  const totalArsFmt = new Intl.NumberFormat('es-AR', { maximumFractionDigits: 2 }).format(d.totalExpensesArs || 0);
  document.getElementById('expTotalArs').innerText = 'Total: $ ' + totalArsFmt + (d.hasUnconvertedUsd ? ' (+USD)' : ' ARS');
  document.getElementById('expList').innerHTML = d.expenses.slice(0,15).map(e => {
    const arsEq = (e.currency === 'USD' && d.usdToArsRate > 0)
      ? '<div class="sub">≈ $ ' + new Intl.NumberFormat('es-AR', { maximumFractionDigits: 0 }).format(e.amount * d.usdToArsRate) + ' ARS</div>'
      : '';
    return '<div class="item"><div><b>'+esc(e.title)+'</b><div class="sub">'+esc(e.category)+' · '+esc(e.date)+'</div></div>' +
      '<div style="text-align:right"><div class="row"><b>'+esc(e.currency)+' '+e.amount+'</b><button class="del" onclick="delExp(\''+esc(e.id)+'\')">✕</button></div>'+arsEq+'</div></div>';
  }).join('') || '<div class="sub">Sin gastos</div>';

  document.getElementById('taskList').innerHTML = d.tasks.map(t =>
    '<div class="item"><label class="row" style="cursor:pointer;flex:1"><input type="checkbox" style="width:auto" '+(t.completed?'checked':'')+' onchange="togTask(\''+esc(t.id)+'\')"/>' +
    '<span class="'+(t.completed?'done':'')+'">'+esc(t.title)+'</span></label><button class="del" onclick="delTask(\''+esc(t.id)+'\')">✕</button></div>'
  ).join('') || '<div class="sub">Sin tareas</div>';

  document.getElementById('matList').innerHTML = d.materials.map(m =>
    '<div class="item"><label class="row" style="cursor:pointer;flex:1"><input type="checkbox" style="width:auto" '+(m.packed?'checked':'')+' onchange="togMat(\''+esc(m.id)+'\')"/>' +
    '<span class="'+(m.packed?'done':'')+'">'+esc(m.name)+'</span></label><span class="sub">'+esc(m.group)+'</span></div>'
  ).join('') || '<div class="sub">Sin materiales</div>';

  document.getElementById('evList').innerHTML = d.events.map(ev =>
    '<div class="item"><div><b>'+esc(ev.summary)+'</b><div class="sub">'+esc(ev.time)+(ev.location?' · '+esc(ev.location):'')+'</div></div></div>'
  ).join('') || '<div class="sub">Vincula Google Calendar en tu teléfono para ver eventos.</div>';
}

async function sendCapture(){const el=document.getElementById('capTxt');if(!el.value.trim())return;await api('/api/capture','POST',{text:el.value});el.value='';setTimeout(refresh,1200);}
async function addExpense(){const t=document.getElementById('expTitle'),a=document.getElementById('expAmt'),c=document.getElementById('expCur');if(!t.value.trim()||!(+a.value>0))return;await api('/api/expense','POST',{title:t.value,amount:+a.value,currency:c.value,category:'OTROS'});t.value='';a.value='';setTimeout(refresh,500);}
async function delExp(id){await api('/api/expense/delete','POST',{id});setTimeout(refresh,500);}
async function addTask(){const el=document.getElementById('taskTitle');if(!el.value.trim())return;await api('/api/task','POST',{title:el.value});el.value='';setTimeout(refresh,500);}
async function togTask(id){await api('/api/task/toggle','POST',{id});setTimeout(refresh,500);}
async function delTask(id){await api('/api/task/delete','POST',{id});setTimeout(refresh,500);}
async function addMaterial(){const el=document.getElementById('matName');if(!el.value.trim())return;await api('/api/material','POST',{name:el.value});el.value='';setTimeout(refresh,500);}
async function togMat(id){await api('/api/material/toggle','POST',{id});setTimeout(refresh,500);}
setInterval(refresh, 6000);
</script>
</body>
</html>
""".trimIndent()
}
