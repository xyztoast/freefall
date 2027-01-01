// Protocol between the Worker and connected Freefall clients.
export const PROTOCOL_VERSION = 1;

export interface Command {
  type: "command";
  id: string;
  operation: string;
  args: Record<string, unknown>;
  capability: string;
  timestamp: number;
  protocolVersion: number;
}

export interface Result {
  type: "result";
  id: string;
  ok: boolean;
  data?: unknown;
  error?: { code: string; message: string };
}

function tool(name: string, capability: string, description: string, props: Record<string, object> = {}) {
  return {
    name,
    capability,
    description,
    inputSchema: { type: "object", properties: props, required: Object.keys(props), additionalProperties: false },
  };
}
const str = (description: string) => ({ type: "string", description });

export const TOOLS = [
  // Remote workflows are composed only from existing, permission-checked Android actions.
  tool("run_feature", "apps", "Run a remotely published Freefall feature built from existing Android actions.", {
    feature_id: str("Feature ID returned by the feature catalog")
  }),

  // Android
  tool("connection_status", "none", "Check whether the Android device is connected."),
  tool("device_info", "device_info", "Get model, manufacturer and Android version."),
  tool("battery_info", "device_info", "Get battery level and charging state."),
  tool("storage_info", "device_info", "Get free and total storage."),
  tool("network_info", "device_info", "Get network connectivity."),
  tool("list_apps", "apps", "List installed apps Android allows Freefall to see."),
  tool("launch_app", "apps", "Open an installed Android app.", { package: str("Android package name") }),
  tool("open_url", "web", "Open a web link on the Android device.", { url: str("http or https URL") }),
  tool("screenshot", "screen", "See the Android screen as an image. Use this for games and whenever screen_read finds nothing."),
  tool("screen_read", "screen", "List text and buttons on the Android screen with their pixel positions. Call before tapping."),
  tool("tap", "screen", "Tap a point on the Android screen.", { x: str("pixels from left"), y: str("pixels from top") }),
  tool("hold", "screen", "Press and keep holding one point on the Android screen for up to 30 seconds.", {
    x: str("pixels from left"), y: str("pixels from top"),
    duration_ms: str("How long to hold, from 100 to 30000 milliseconds")
  }),
  tool("swipe", "screen", "Swipe between two points on the Android screen.", { x1: str("start x"), y1: str("start y"), x2: str("end x"), y2: str("end y") }),
  tool("drag", "screen", "Drag from one point to another on Android, keeping contact for up to 30 seconds.", {
    x1: str("start x"), y1: str("start y"), x2: str("end x"), y2: str("end y"),
    duration_ms: str("How long the drag lasts, from 100 to 30000 milliseconds")
  }),
  tool("type_text", "screen", "Type into the focused Android text field. Tap the field first.", { text: str("text to type"), submit: str("yes to press enter or send afterwards, otherwise no") }),
  tool("press_button", "screen", "Press an Android navigation button.", { button: str("back, home or recents") }),

  tool("key_press", "screen", "Hold one or more keyboard keys on Android, then release them automatically. Needs the Shizuku app running. Returns as soon as the keys go down.", {
    keys: str("Comma-separated: a-z, 0-9, space, shift, ctrl, alt, enter, escape, tab, backspace, up, down, left, right, slash, f5. Example: w,space"),
    duration_ms: str("How long to hold the keys, from 20 to 10000 milliseconds")
  }),

  tool("mouse", "screen", "Use a mouse on Android. Needs the Shizuku app running. A click returns as soon as the button goes down.", {
    action: str("click, move (put the pointer at x,y) or look (turn a game camera by a distance)"),
    x: str("click or move: pixels from left. look: distance right, negative for left"),
    y: str("click or move: pixels from top. look: distance down, negative for up"),
    button: str("left, right or middle. Only used by click, otherwise send left"),
    duration_ms: str("How long a click is held, from 20 to 10000. Only used by click, otherwise send 100")
  }),

  // Windows desktop. Separate names keep existing Android MCP clients compatible.
  tool("windows_connection_status", "none", "Check whether the Windows computer is connected."),
  tool("windows_device_info", "device_info", "Get Windows computer and operating system information."),
  tool("windows_battery_info", "device_info", "Get laptop battery level and charging state, when available."),
  tool("windows_storage_info", "device_info", "Get local drive free and total storage."),
  tool("windows_network_info", "device_info", "Get Windows network connectivity information."),
  tool("windows_list_apps", "apps", "List apps available from the Windows Start menu."),
  tool("windows_launch_app", "apps", "Open an app returned by windows_list_apps.", { appId: str("Exact AppID returned by windows_list_apps") }),
  tool("windows_open_url", "web", "Open an http or https link in the Windows default browser.", { url: str("http or https URL") }),
  tool("windows_screenshot", "screen", "See the Windows desktop as an image. Coordinates use the returned screenshot dimensions."),
  tool("windows_screen_read", "screen", "Read visible Windows UI text and controls with their pixel positions. Call before clicking."),
  tool("windows_tap", "screen", "Click a point on the Windows desktop.", { x: str("pixels from left"), y: str("pixels from top") }),
  tool("windows_swipe", "screen", "Drag from one point to another on the Windows desktop.", { x1: str("start x"), y1: str("start y"), x2: str("end x"), y2: str("end y") }),
  tool("windows_type_text", "screen", "Type into the focused Windows field. Click the field first.", { text: str("text to type"), submit: str("yes to press enter afterwards, otherwise no") }),
  tool("windows_press_button", "screen", "Press a common Windows navigation key or shortcut.", { button: str("escape, enter, tab, alt+tab, ctrl+tab, ctrl+l, backspace, delete, home, end, up, down, left, right or win+d") }),
  tool("windows_key_press", "screen", "Hold one or more keys on the active Windows desktop, then release them automatically.", {
    keys: str("Comma-separated key names, such as w,space or shift,left"),
    duration_ms: str("How long to hold the keys, from 20 to 10000 milliseconds")
  }),
];
