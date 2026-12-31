const { execFile } = require("node:child_process");
const { promisify } = require("node:util");

const execFileAsync = promisify(execFile);

const SCRIPT = String.raw`$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes

$native = @"
using System;
using System.Runtime.InteropServices;
[StructLayout(LayoutKind.Sequential)]
public struct FFKeyInput {
  public ushort wVk;
  public ushort wScan;
  public uint dwFlags;
  public uint time;
  public UIntPtr dwExtraInfo;
}
[StructLayout(LayoutKind.Explicit)]
public struct FFInputUnion { [FieldOffset(0)] public FFKeyInput ki; }
[StructLayout(LayoutKind.Sequential)]
public struct FFInput { public uint type; public FFInputUnion U; }
public static class FreefallNative {
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern void mouse_event(uint flags, uint dx, uint dy, uint data, UIntPtr extra);
  [DllImport("user32.dll")] public static extern void keybd_event(byte key, byte scan, uint flags, UIntPtr extra);
  [DllImport("user32.dll", SetLastError=true)]
  public static extern uint SendInput(uint count, FFInput[] inputs, int size);
  public static void SendUnicode(char character) {
    FFInput down = new FFInput();
    down.type = 1;
    down.U.ki.wScan = character;
    down.U.ki.dwFlags = 4;
    FFInput up = down;
    up.U.ki.dwFlags = 6;
    SendInput(2, new FFInput[] { down, up }, Marshal.SizeOf(typeof(FFInput)));
  }
}
"@
Add-Type -TypeDefinition $native

$payloadJson = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String("__PAYLOAD__"))
$payload = ConvertFrom-Json -InputObject $payloadJson
[void][FreefallNative]::SetProcessDPIAware()
$bounds = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
$scale = [Math]::Max(1.0, [Math]::Max($bounds.Width, $bounds.Height) / 1024.0)

function Write-Result($value) {
  $json = ConvertTo-Json -InputObject $value -Compress -Depth 8
  [Console]::Out.Write($json)
}
function Get-PhysicalPoint([double]$x, [double]$y) {
  if ($x -lt 0 -or $y -lt 0 -or $x -gt ($bounds.Width / $scale) -or $y -gt ($bounds.Height / $scale)) {
    throw "Coordinates are outside the primary display."
  }
  return @{
    X = [int]($bounds.Left + [Math]::Round($x * $scale))
    Y = [int]($bounds.Top + [Math]::Round($y * $scale))
  }
}
function Send-Chord([int[]]$keys) {
  foreach ($key in $keys) { [FreefallNative]::keybd_event([byte]$key, 0, 0, [UIntPtr]::Zero) }
  for ($i = $keys.Length - 1; $i -ge 0; $i--) {
    [FreefallNative]::keybd_event([byte]$keys[$i], 0, 2, [UIntPtr]::Zero)
  }
}
function Send-Unicode([string]$value) {
  if ($value.Length -gt 4000) { throw "Text is too long (maximum 4000 characters)." }
  foreach ($character in $value.ToCharArray()) {
    [FreefallNative]::SendUnicode([char]$character)
  }
}
function Get-VirtualKeyCode([string]$name) {
  $key = $name.Trim().ToLowerInvariant()
  if ($key -match '^[a-z]$') { return [int][char]$key.ToUpperInvariant() }
  if ($key -match '^[0-9]$') { return [int][char]$key }
  if ($key -match '^f([1-9]|1[0-2])$') { return 0x6F + [int]$Matches[1] }
  $map = @{
    "space" = 0x20; "enter" = 0x0D; "escape" = 0x1B; "tab" = 0x09
    "shift" = 0x10; "ctrl" = 0x11; "control" = 0x11; "alt" = 0x12
    "backspace" = 0x08; "delete" = 0x2E; "insert" = 0x2D
    "home" = 0x24; "end" = 0x23; "pageup" = 0x21; "pagedown" = 0x22
    "up" = 0x26; "down" = 0x28; "left" = 0x25; "right" = 0x27
    "capslock" = 0x14; "printscreen" = 0x2C; "pause" = 0x13
  }
  if (-not $map.ContainsKey($key)) { throw "Unsupported key name: $name" }
  return [int]$map[$key]
}
function Get-ScreenFactor { return $scale }

try {
  switch ([string]$payload.operation) {
    "device_info" {
      $computer = Get-CimInstance Win32_ComputerSystem
      $os = Get-CimInstance Win32_OperatingSystem
      Write-Result @{
        manufacturer = [string]$computer.Manufacturer
        model = [string]$computer.Model
        computerName = [string]$computer.Name
        windows = [string]$os.Caption
        version = [string]$os.Version
      }
    }
    "battery_info" {
      $battery = Get-CimInstance Win32_Battery | Select-Object -First 1
      if ($null -eq $battery) {
        Write-Result @{ available = $false; message = "No battery was detected." }
      } else {
        Write-Result @{
          available = $true
          percent = [int]$battery.EstimatedChargeRemaining
          status = [int]$battery.BatteryStatus
        }
      }
    }
    "storage_info" {
      $drives = @(Get-CimInstance Win32_LogicalDisk -Filter "DriveType=3" |
        ForEach-Object { @{ drive = [string]$_.DeviceID; freeBytes = [long]$_.FreeSpace; totalBytes = [long]$_.Size } })
      Write-Result @{ drives = $drives }
    }
    "network_info" {
      $interfaces = @([System.Net.NetworkInformation.NetworkInterface]::GetAllNetworkInterfaces() |
        Where-Object { $_.OperationalStatus -eq "Up" } |
        ForEach-Object {
          $addresses = @($_.GetIPProperties().UnicastAddresses |
            Where-Object { $_.Address.AddressFamily -eq [System.Net.Sockets.AddressFamily]::InterNetwork } |
            ForEach-Object { $_.Address.ToString() })
          @{ name = $_.Name; type = $_.NetworkInterfaceType.ToString(); addresses = $addresses }
        })
      Write-Result @{ online = [System.Net.NetworkInformation.NetworkInterface]::GetIsNetworkAvailable(); interfaces = $interfaces }
    }
    "list_apps" {
      $apps = @(Get-StartApps | Sort-Object Name | Select-Object -First 120 |
        ForEach-Object { @{ name = [string]$_.Name; appId = [string]$_.AppID } })
      Write-Result @{ apps = $apps }
    }
    "launch_app" {
      $appId = [string]$payload.args.appId
      if ([string]::IsNullOrWhiteSpace($appId)) { throw "An appId is required." }
      $match = Get-StartApps | Where-Object { $_.AppID -ceq $appId } | Select-Object -First 1
      if ($null -eq $match) { throw "That app is not in the Windows Start menu list." }
      Start-Process -FilePath "explorer.exe" -ArgumentList ("shell:AppsFolder\" + $match.AppID) | Out-Null
      Write-Result @{ opened = $true; name = [string]$match.Name }
    }
    "open_url" {
      $target = [string]$payload.args.url
      if ($target -notmatch '^https?://') { throw "Only http and https links are allowed." }
      $uri = [Uri]$target
      if ($uri.Scheme -notin @("http", "https")) { throw "Only http and https links are allowed." }
      Start-Process -FilePath $uri.AbsoluteUri | Out-Null
      Write-Result @{ opened = $true; url = $uri.AbsoluteUri }
    }
    "screenshot" {
      $bitmap = New-Object System.Drawing.Bitmap($bounds.Width, $bounds.Height)
      $graphics = [System.Drawing.Graphics]::FromImage($bitmap)
      $graphics.CopyFromScreen($bounds.Left, $bounds.Top, 0, 0, $bounds.Size)
      $width = [Math]::Max(1, [int][Math]::Round($bounds.Width / $scale))
      $height = [Math]::Max(1, [int][Math]::Round($bounds.Height / $scale))
      if ($scale -gt 1) {
        $small = New-Object System.Drawing.Bitmap($width, $height)
        $smallGraphics = [System.Drawing.Graphics]::FromImage($small)
        $smallGraphics.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
        $smallGraphics.DrawImage($bitmap, 0, 0, $width, $height)
        $smallGraphics.Dispose()
        $bitmap.Dispose()
        $bitmap = $small
      }
      $stream = New-Object System.IO.MemoryStream
      $bitmap.Save($stream, [System.Drawing.Imaging.ImageFormat]::Jpeg)
      $image = [Convert]::ToBase64String($stream.ToArray())
      $stream.Dispose()
      $bitmap.Dispose()
      $graphics.Dispose()
      Write-Result @{ image = $image; width = $width; height = $height }
    }
    "screen_read" {
      $root = [System.Windows.Automation.AutomationElement]::RootElement
      $walker = [System.Windows.Automation.TreeWalker]::ControlViewWalker
      $stack = New-Object System.Collections.Stack
      $items = New-Object System.Collections.ArrayList
      $stack.Push($root)
      while ($stack.Count -gt 0 -and $items.Count -lt 200) {
        $node = $stack.Pop()
        try {
          $current = $node.Current
          if (-not $current.IsOffscreen) {
            $rectangle = $current.BoundingRectangle
            $name = [string]$current.Name
            $control = [string]$current.ControlType.ProgrammaticName
            $clickable = $control -in @(
              "ControlType.Button", "ControlType.Hyperlink", "ControlType.CheckBox",
              "ControlType.RadioButton", "ControlType.MenuItem", "ControlType.TabItem",
              "ControlType.ListItem", "ControlType.ComboBox"
            )
            $inside = $rectangle.Width -gt 0 -and $rectangle.Height -gt 0 -and
              $rectangle.Right -gt $bounds.Left -and $rectangle.Left -lt $bounds.Right -and
              $rectangle.Bottom -gt $bounds.Top -and $rectangle.Top -lt $bounds.Bottom
            if ($inside -and ($name.Length -gt 0 -or $clickable)) {
              $centerX = [Math]::Max(0, [int][Math]::Round((($rectangle.Left + $rectangle.Right) / 2 - $bounds.Left) / $scale))
              $centerY = [Math]::Max(0, [int][Math]::Round((($rectangle.Top + $rectangle.Bottom) / 2 - $bounds.Top) / $scale))
              [void]$items.Add(@{ text = $name; role = $control.Replace("ControlType.", ""); x = $centerX; y = $centerY; clickable = $clickable })
            }
          }
          $child = $walker.GetLastChild($node)
          $children = New-Object System.Collections.ArrayList
          while ($null -ne $child) {
            [void]$children.Add($child)
            $child = $walker.GetPreviousSibling($child)
          }
          foreach ($entry in $children) { $stack.Push($entry) }
        } catch { }
      }
      Write-Result @{ items = @($items.ToArray()) }
    }
    "tap" {
      $point = Get-PhysicalPoint ([double]$payload.args.x) ([double]$payload.args.y)
      [void][FreefallNative]::SetCursorPos($point.X, $point.Y)
      Start-Sleep -Milliseconds 35
      [FreefallNative]::mouse_event(2, 0, 0, 0, [UIntPtr]::Zero)
      [FreefallNative]::mouse_event(4, 0, 0, 0, [UIntPtr]::Zero)
      Write-Result @{ clicked = $true }
    }
    "swipe" {
      $start = Get-PhysicalPoint ([double]$payload.args.x1) ([double]$payload.args.y1)
      $finish = Get-PhysicalPoint ([double]$payload.args.x2) ([double]$payload.args.y2)
      [void][FreefallNative]::SetCursorPos($start.X, $start.Y)
      [FreefallNative]::mouse_event(2, 0, 0, 0, [UIntPtr]::Zero)
      for ($step = 1; $step -le 24; $step++) {
        $x = [int]($start.X + (($finish.X - $start.X) * $step / 24))
        $y = [int]($start.Y + (($finish.Y - $start.Y) * $step / 24))
        [FreefallNative]::SetCursorPos($x, $y) | Out-Null
        Start-Sleep -Milliseconds 12
      }
      [FreefallNative]::mouse_event(4, 0, 0, 0, [UIntPtr]::Zero)
      Write-Result @{ dragged = $true }
    }
    "type_text" {
      Send-Unicode ([string]$payload.args.text)
      if ([string]$payload.args.submit -eq "yes") { Send-Chord @(13) }
      Write-Result @{ typed = $true }
    }
    "press_button" {
      $button = ([string]$payload.args.button).ToLowerInvariant()
      $keys = @{
        "escape" = @(27); "enter" = @(13); "tab" = @(9); "alt+tab" = @(18,9)
        "ctrl+tab" = @(17,9); "ctrl+l" = @(17,76); "backspace" = @(8); "delete" = @(46)
        "home" = @(36); "end" = @(35); "up" = @(38); "down" = @(40)
        "left" = @(37); "right" = @(39); "win+d" = @(91,68)
      }
      if (-not $keys.ContainsKey($button)) { throw "That key or shortcut is not supported." }
      Send-Chord $keys[$button]
      Write-Result @{ pressed = $button }
    }
    "key_press" {
      $rawKeys = @(([string]$payload.args.keys).Split(",") | ForEach-Object { $_.Trim() } | Where-Object { $_.Length -gt 0 })
      if ($rawKeys.Count -lt 1 -or $rawKeys.Count -gt 4) { throw "Provide between 1 and 4 keys." }
      $codes = @($rawKeys | ForEach-Object { Get-VirtualKeyCode $_ })
      if (@($codes | Select-Object -Unique).Count -ne $codes.Count) { throw "Do not repeat the same key." }
      $duration = 0
      if (-not [int]::TryParse([string]$payload.args.duration_ms, [ref]$duration) -or $duration -lt 20 -or $duration -gt 10000) {
        throw "duration_ms must be between 20 and 10000."
      }
      $pressed = New-Object System.Collections.ArrayList
      try {
        foreach ($code in $codes) {
          [FreefallNative]::keybd_event([byte]$code, 0, 0, [UIntPtr]::Zero)
          [void]$pressed.Add($code)
        }
        Start-Sleep -Milliseconds $duration
      } finally {
        for ($i = $pressed.Count - 1; $i -ge 0; $i--) {
          [FreefallNative]::keybd_event([byte]$pressed[$i], 0, 2, [UIntPtr]::Zero)
        }
      }
      Write-Result @{ keys = $rawKeys; heldMs = $duration; released = $true }
    }
    default { throw "Unsupported Windows operation." }
  }
} catch {
  Write-Result @{ error = $_.Exception.Message }
  exit 1
}
`;

async function run(operation, args = {}) {
  if (process.platform !== "win32") {
    throw new Error("Windows control is only available on Windows 10 and newer.");
  }
  const payload = Buffer.from(JSON.stringify({ operation, args }), "utf8").toString("base64");
  const script = SCRIPT.replace("__PAYLOAD__", payload);
  const encoded = Buffer.from(script, "utf16le").toString("base64");

  let stdout;
  try {
    ({ stdout } = await execFileAsync(
      "powershell.exe",
      ["-NoLogo", "-NoProfile", "-NonInteractive", "-STA", "-ExecutionPolicy", "Bypass", "-EncodedCommand", encoded],
      { windowsHide: true, timeout: 30000, maxBuffer: 14 * 1024 * 1024 }
    ));
  } catch (error) {
    const output = error.stdout || "";
    if (output.trim()) {
      try {
        const parsed = JSON.parse(output.trim());
        throw new Error(parsed.error || error.message);
      } catch (parseError) {
        if (parseError instanceof SyntaxError) throw new Error(error.stderr?.trim() || error.message);
        throw parseError;
      }
    }
    throw new Error(error.stderr?.trim() || error.message);
  }

  let result;
  try {
    result = JSON.parse(stdout.trim());
  } catch {
    throw new Error("Windows returned an unreadable response.");
  }
  if (result && result.error) throw new Error(result.error);
  return result;
}

module.exports = { run };
