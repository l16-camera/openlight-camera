#!/usr/bin/env python3
"""Local MCP stdio server for an OpenLight build on a USB-connected Light L16."""

import argparse
import base64
import json
import re
import subprocess
import sys
import uuid


def adb(*args):
    command = ["adb"]
    if options.serial:
        command.extend(["-s", options.serial])
    return subprocess.run(
        command + list(args), check=True, capture_output=True, timeout=25
    ).stdout


def focused_window():
    windows = adb("shell", "dumpsys", "window", "windows").decode()
    return next((line.strip() for line in windows.splitlines() if "mCurrentFocus=" in line), "")


def require_openlight():
    focus = focused_window()
    if f" {options.package}/" not in focus:
        raise ValueError(f"Expected {options.package} in foreground. Observed {focus}")


def tool(name, description, properties=None):
    properties = properties or {}
    return {
        "name": name,
        "description": description,
        "inputSchema": {
            "type": "object",
            "properties": properties,
            "required": list(properties),
            "additionalProperties": False,
        },
    }


coordinate = {"type": "integer", "minimum": 0, "maximum": 4096}
tools = [
    tool("launch", "Open the selected OpenLight build."),
    tool("state", "Read the focused window and Camera2 request/result metadata."),
    tool("screenshot", "Capture the current L16 screen as PNG."),
    tool("ui_tree", "Read the Android UI hierarchy while OpenLight is in the foreground."),
    tool("tap", "Tap a screen coordinate in OpenLight.", {"x": coordinate, "y": coordinate}),
    tool("swipe", "Swipe between screen coordinates in OpenLight.", {
        **dict.fromkeys(("x1", "y1", "x2", "y2"), coordinate),
        "duration_ms": {"type": "integer", "minimum": 1, "maximum": 3000},
    }),
    tool("set_focal_length", "Set equivalent focal length through OpenLight's test intent.", {
        "mm": {"type": "integer", "minimum": 28, "maximum": 150},
    }),
]


def call_tool(name, args):
    spec = next((item["inputSchema"] for item in tools if item["name"] == name), None)
    if spec is None or not isinstance(args, dict) or args.keys() != spec["properties"].keys():
        raise ValueError("Unknown tool or invalid arguments")
    for key, bounds in spec["properties"].items():
        if type(args[key]) is not int or not bounds["minimum"] <= args[key] <= bounds["maximum"]:
            raise ValueError(f"Invalid {key}")

    if name == "screenshot":
        return [{
            "type": "image", "mimeType": "image/png",
            "data": base64.b64encode(adb("exec-out", "screencap", "-p")).decode("ascii"),
        }]
    if name == "launch":
        result = adb("shell", "am", "start", "-n", options.package + "/openlight.co.camera.CameraActivity").decode()
    elif name == "state":
        dump = adb("shell", "dumpsys", "media.camera").decode()
        keys = re.compile(r"android\.(lens\.focalLength|scaler\.cropRegion|control\.captureIntent)|co\.light\.zoom_factor")
        lines = dump.splitlines()
        result = [focused_window()]
        for index, line in enumerate(lines):
            if "Client Package Name:" in line or "Last request sent:" in line:
                result.append(line.strip())
            elif keys.search(line) and index + 1 < len(lines) and line.lstrip().startswith(("android.", "co.light.")):
                result.append(f"{line.strip()} {lines[index + 1].strip()}")
        result = "\n".join(result)
    else:
        require_openlight()
        if name == "ui_tree":
            path = f"/data/local/tmp/openlight-ui-{uuid.uuid4().hex}.xml"
            try:
                adb("shell", "uiautomator", "dump", path)
                result = adb("exec-out", "cat", path).decode()
            finally:
                adb("shell", "rm", "-f", path)
        elif name == "tap":
            adb("shell", "input", "tap", str(args["x"]), str(args["y"]))
            result = "Tap sent."
        elif name == "swipe":
            coordinates = [str(args[key]) for key in ("x1", "y1", "x2", "y2", "duration_ms")]
            adb("shell", "input", "swipe", *coordinates)
            result = "Swipe sent."
        elif name == "set_focal_length":
            result = adb("shell", "am", "broadcast", "-a", "openlight.co.intent.CITEST_INTENT",
                         "-p", options.package, "--es", "focal_length_test", str(args["mm"])).decode()
    return [{"type": "text", "text": result}]


def dispatch(message):
    method = message.get("method")
    if method == "initialize":
        version = message.get("params", {}).get("protocolVersion")
        return {
            "protocolVersion": version if version in ("2024-11-05", "2025-03-26", "2025-06-18", "2025-11-25") else "2024-11-05",
            "capabilities": {"tools": {}},
            "serverInfo": {"name": "openlight-l16-ui", "version": "1.0.0"},
        }
    if method == "ping":
        return {}
    if method == "tools/list":
        return {"tools": tools}
    if method == "tools/call":
        params = message.get("params", {})
        try:
            return {"content": call_tool(params.get("name"), params.get("arguments", {}))}
        except (ValueError, OSError, subprocess.SubprocessError) as error:
            return {"isError": True, "content": [{"type": "text", "text": str(error)}]}
    raise LookupError("Method not found")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", help="ADB serial when multiple devices are connected")
    parser.add_argument("--package", default="openlight.co.cpreview",
                        choices=("openlight.co.cpreview", "openlight.co.lightcamera", "openlight.co.rawdiagnostics"))
    options = parser.parse_args()
    for line in sys.stdin:
        try:
            message = json.loads(line)
        except json.JSONDecodeError:
            print(json.dumps({"jsonrpc": "2.0", "id": None, "error": {"code": -32700, "message": "Parse error"}}), flush=True)
            continue
        if not isinstance(message, dict) or "id" not in message:
            continue
        reply = {"jsonrpc": "2.0", "id": message["id"]}
        try:
            reply["result"] = dispatch(message)
        except LookupError as error:
            reply["error"] = {"code": -32601, "message": str(error)}
        print(json.dumps(reply), flush=True)
