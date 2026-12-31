const { app, BrowserWindow, ipcMain, dialog, safeStorage } = require("electron");
const path = require("node:path");
const fs = require("node:fs");
const WebSocket = require("ws");
const windows = require("./windows");

const DEFAULT_PERMISSIONS = { device_info: false, apps: false, web: false, screen: false };
const WINDOWS_OPERATIONS = new Set([
  "windows_connection_status", "windows_device_info", "windows_battery_info", "windows_storage_info",
  "windows_network_info", "windows_list_apps", "windows_launch_app", "windows_open_url",
  "windows_screenshot", "windows_screen_read", "windows_tap", "windows_swipe",
  "windows_type_text", "windows_press_button", "windows_key_press"
]);
const REQUIRED_CAPABILITY = {
  windows_device_info: "device_info", windows_battery_info: "device_info",
  windows_storage_info: "device_info", windows_network_info: "device_info",
  windows_list_apps: "apps", windows_launch_app: "apps",
  windows_open_url: "web", windows_screenshot: "screen", windows_screen_read: "screen",
  windows_tap: "screen", windows_swipe: "screen", windows_type_text: "screen",
  windows_press_button: "screen", windows_key_press: "screen"
};

let mainWindow;
let socket = null;
let reconnectTimer = null;
let reconnectDelay = 1000;
let wanted = false;
let status = "Disconnected";
let config = {
  workerUrl: "", token: null, permissions: { ...DEFAULT_PERMISSIONS },
  instructions: "", autoConnect: false, history: []
};
const seen = new Set();
let lastInstructions = "";
let lastCommandAt = 0;
const configPath = () => path.join(app.getPath("userData"), "freefall.json");

function saveConfig() {
  const stored = {
    workerUrl: config.workerUrl,
    permissions: config.permissions,
    instructions: config.instructions,
    autoConnect: config.autoConnect,
    history: config.history,
    encryptedToken: null
  };
  if (config.token) {
    if (!safeStorage.isEncryptionAvailable()) throw new Error("Windows secure storage is unavailable, so the pairing token cannot be saved safely.");
    stored.encryptedToken = safeStorage.encryptString(config.token).toString("base64");
  }
  fs.mkdirSync(path.dirname(configPath()), { recursive: true });
  fs.writeFileSync(configPath(), JSON.stringify(stored, null, 2), "utf8");
}

function loadConfig() {
  try {
    const stored = JSON.parse(fs.readFileSync(configPath(), "utf8"));
    config.workerUrl = typeof stored.workerUrl === "string" ? stored.workerUrl : "";
    config.permissions = { ...DEFAULT_PERMISSIONS, ...(stored.permissions || {}) };
    config.instructions = typeof stored.instructions === "string" ? stored.instructions : "";
    config.autoConnect = stored.autoConnect === true;
    config.history = Array.isArray(stored.history) ? stored.history.slice(0, 100) : [];
    if (stored.encryptedToken && safeStorage.isEncryptionAvailable()) {
      config.token = safeStorage.decryptString(Buffer.from(stored.encryptedToken, "base64"));
    }
  } catch { }
}

function publicState() {
  return {
    status, workerUrl: config.workerUrl, paired: Boolean(config.token),
    permissions: { ...config.permissions }, instructions: config.instructions,
    autoConnect: config.autoConnect, history: [...config.history]
  };
}
function updateStatus(next) {
  status = next;
  if (mainWindow && !mainWindow.isDestroyed()) mainWindow.webContents.send("state:update", publicState());
}
function addActivity(operation, message) {
  const entry = { time: new Date().toISOString(), text: operation + ": " + message };
  config.history.unshift(entry);
  config.history = config.history.slice(0, 100);
  try { saveConfig(); } catch { }
  if (mainWindow && !mainWindow.isDestroyed()) {
    mainWindow.webContents.send("activity:add", entry);
    mainWindow.webContents.send("state:update", publicState());
  }
}
function validateWorkerUrl(value) {
  let parsed;
  try { parsed = new URL(value); } catch { throw new Error("Enter a valid Worker URL."); }
  if (parsed.protocol !== "https:") throw new Error("The Worker URL must start with https://.");
  if (parsed.username || parsed.password || parsed.search || parsed.hash || parsed.pathname !== "/") {
    throw new Error("Enter only the Worker origin, without a path, query or credentials.");
  }
  return parsed.origin;
}
function sendResult(command, ok, value, notes) {
  if (!socket || socket.readyState !== WebSocket.OPEN) return;
  const result = { type: "result", id: command.id, ok };
  if (ok) result.data = value;
  else result.error = { code: "windows_error", message: String(value || "The action failed.") };
  if (notes) result.notes = notes;
  try { socket.send(JSON.stringify(result)); } catch { }
}
async function approval(command) {
  const summary = JSON.stringify(command.args || {}, null, 2).slice(0, 1400);
  const response = await dialog.showMessageBox(mainWindow || undefined, {
    type: "question", title: "Freefall permission", message: "Allow this Windows action?",
    detail: command.operation + (summary && summary !== "{}" ? "\n\n" + summary : ""),
    buttons: ["Allow once", "Deny"], defaultId: 1, cancelId: 1, noLink: true
  });
  return response.response === 0;
}
async function handleCommand(raw) {
  let command;
  try { command = JSON.parse(raw); } catch { return; }
  if (!command || command.type !== "command" || typeof command.id !== "string") return;
  if (seen.has(command.id)) return;
  seen.add(command.id);
  if (seen.size > 500) seen.clear();
  if (command.protocolVersion !== 1) return sendResult(command, false, "Unsupported protocol version.");
  if (!WINDOWS_OPERATIONS.has(command.operation)) {
    sendResult(command, false, "Unsupported Windows operation.");
    addActivity(String(command.operation || "unknown"), "unsupported");
    return;
  }
  try {
    if (command.operation === "windows_connection_status") {
      sendResult(command, true, { connected: Boolean(socket && socket.readyState === WebSocket.OPEN), platform: "windows" });
      return;
    }
    const capability = String(command.capability || "");
    if (capability !== REQUIRED_CAPABILITY[command.operation]) {
      sendResult(command, false, "The requested capability does not match this action.");
      return;
    }
    if (!Object.prototype.hasOwnProperty.call(DEFAULT_PERMISSIONS, capability)) {
      sendResult(command, false, "Unknown permission category.");
      return;
    }
    if (config.permissions[capability] !== true) {
      const allowed = await approval(command);
      if (!allowed) {
        sendResult(command, false, "Denied by the user.");
        addActivity(command.operation.replace(/^windows_/, ""), "denied");
        return;
      }
    }
    const operation = command.operation.slice("windows_".length);
    const data = await windows.run(operation, command.args || {});
    let notes;
    const now = Date.now();
    if (config.instructions.trim() && (config.instructions !== lastInstructions || now - lastCommandAt > 600000)) {
      notes = "The user's custom instructions: " + config.instructions.trim();
      lastInstructions = config.instructions;
    }
    lastCommandAt = now;
    sendResult(command, true, data, notes);
    addActivity(operation, "done");
  } catch (error) {
    const message = error && error.message ? error.message : "The action failed.";
    sendResult(command, false, message);
    addActivity(String(command.operation).replace(/^windows_/, ""), "failed — " + message);
  }
}
function scheduleReconnect() {
  if (!wanted || reconnectTimer) return;
  updateStatus("Reconnecting");
  reconnectTimer = setTimeout(() => { reconnectTimer = null; openSocket(); }, reconnectDelay);
  reconnectDelay = Math.min(reconnectDelay * 2, 30000);
}
function openSocket() {
  if (!wanted) return;
  if (!config.token || !config.workerUrl) return updateStatus("Pair this computer first");
  if (process.platform !== "win32") return updateStatus("Windows only");
  updateStatus("Connecting");
  const endpoint = config.workerUrl.replace(/\/+$/, "") + "/ws?platform=windows";
  const current = new WebSocket(endpoint, {
    headers: { Authorization: "Bearer " + config.token }, handshakeTimeout: 15000
  });
  socket = current;
  current.on("open", () => {
    if (socket !== current) return;
    reconnectDelay = 1000;
    updateStatus("Connected");
  });
  current.on("message", (data) => { if (socket === current) void handleCommand(data.toString()); });
  current.on("unexpected-response", (_request, response) => {
    if (socket !== current) return;
    if (response.statusCode === 401) {
      wanted = false;
      updateStatus("Pairing removed — pair again");
    } else scheduleReconnect();
  });
  current.on("close", () => {
    if (socket !== current) return;
    socket = null;
    if (wanted) scheduleReconnect();
    else updateStatus("Disconnected");
  });
  current.on("error", () => {
    if (socket === current && current.readyState !== WebSocket.OPEN) updateStatus("Connection failed");
  });
}
async function pair(workerUrl, code) {
  const origin = validateWorkerUrl(String(workerUrl || "").trim().replace(/\/+$/, ""));
  const pairingCode = String(code || "").trim();
  if (!/^\d{8}$/.test(pairingCode)) throw new Error("The pairing code must be 8 digits.");
  updateStatus("Pairing");
  const response = await fetch(origin + "/pair", {
    method: "POST", headers: { "content-type": "application/json" },
    body: JSON.stringify({ code: pairingCode, platform: "windows" })
  });
  const body = await response.json().catch(() => ({}));
  if (!response.ok || typeof body.token !== "string") {
    throw new Error(body.error === "invalid_or_expired_code" ? "That pairing code is wrong or expired." : "Pairing failed.");
  }
  config.workerUrl = origin;
  config.token = body.token;
  wanted = true;
  saveConfig();
  updateStatus("Paired — connecting");
  openSocket();
  addActivity("pair", "Windows computer paired");
  return publicState();
}
function connect() {
  if (!config.token) throw new Error("Pair this computer first.");
  wanted = true;
  if (socket && socket.readyState === WebSocket.OPEN) {
    updateStatus("Connected");
    return publicState();
  }
  openSocket();
  return publicState();
}
function disconnect() {
  wanted = false;
  clearTimeout(reconnectTimer);
  reconnectTimer = null;
  const current = socket;
  socket = null;
  if (current) current.close(1000, "user disconnected");
  updateStatus("Disconnected");
  return publicState();
}
function forget() {
  disconnect();
  config.workerUrl = "";
  config.token = null;
  config.history = [];
  saveConfig();
  updateStatus("Disconnected");
  return publicState();
}
function saveSettings(input) {
  const permissions = input && input.permissions;
  if (permissions && typeof permissions === "object") {
    for (const key of Object.keys(DEFAULT_PERMISSIONS)) {
      if (typeof permissions[key] === "boolean") config.permissions[key] = permissions[key];
    }
  }
  if (typeof input.instructions === "string") config.instructions = input.instructions.slice(0, 2000);
  if (typeof input.autoConnect === "boolean") config.autoConnect = input.autoConnect;
  saveConfig();
  updateStatus(status);
  return publicState();
}
function createWindow() {
  mainWindow = new BrowserWindow({
    width: 480, height: 760, minWidth: 420, minHeight: 600,
    backgroundColor: "#000000", title: "Freefall", autoHideMenuBar: true,
    webPreferences: {
      preload: path.join(__dirname, "preload.js"),
      contextIsolation: true, nodeIntegration: false, sandbox: true
    }
  });
  mainWindow.loadFile(path.join(__dirname, "index.html"));
  mainWindow.on("closed", () => { mainWindow = null; });
}
app.whenReady().then(() => {
  app.setAppUserModelId("app.freefall.desktop");
  loadConfig();
  createWindow();
  if (config.autoConnect && config.token && process.platform === "win32") {
    wanted = true;
    openSocket();
  }
  app.on("activate", () => { if (BrowserWindow.getAllWindows().length === 0) createWindow(); });
});
ipcMain.handle("state:get", () => publicState());
ipcMain.handle("pair", async (_event, input) => pair(input.workerUrl, input.code));
ipcMain.handle("connect", () => connect());
ipcMain.handle("disconnect", () => disconnect());
ipcMain.handle("forget", () => forget());
ipcMain.handle("settings:save", (_event, input) => saveSettings(input || {}));
app.on("window-all-closed", () => {
  disconnect();
  if (process.platform !== "darwin") app.quit();
});
