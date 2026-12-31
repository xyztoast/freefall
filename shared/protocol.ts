// Protocol between the Worker and the Android app. See docs/protocol.md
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
  tool("connection_status", "none", "Check if the Android phone is connected."),
  tool("device_info", "device_info", "Get model, manufacturer and Android version."),
  tool("battery_info", "device_info", "Get battery level and charging state."),
  tool("storage_info", "device_info", "Get free and total storage."),
  tool("network_info", "device_info", "Get network connectivity."),
  tool("list_apps", "apps", "List installed apps Android allows Freefall to see."),
  tool("launch_app", "apps", "Open an installed app.", { package: str("Android package name") }),
  tool("open_url", "web", "Open a web link in the phone's browser.", { url: str("http or https URL") }),
  tool("screenshot", "screen", "See the screen as an image. Use this for games and whenever screen_read finds nothing."),
  tool("screen_read", "screen", "List text and buttons on the phone screen with their pixel positions. Call before tapping."),
  tool("tap", "screen", "Tap a point on the screen.", { x: str("pixels from left"), y: str("pixels from top") }),
  tool("swipe", "screen", "Swipe between two points.", { x1: str("start x"), y1: str("start y"), x2: str("end x"), y2: str("end y") }),
  tool("type_text", "screen", "Type into the focused text field. Much faster than tapping keys. Tap the field first.", { text: str("text to type"), submit: str("yes to press enter or send afterwards, otherwise no") }),
  tool("press_button", "screen", "Press a navigation button.", { button: str("back, home or recents") }),
];
