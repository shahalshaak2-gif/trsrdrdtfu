#!/usr/bin/env python3
"""
WinController - Multi-Game Liquid Glass 120Hz Receiver (ETS2 | FIFA 22 | GTA V)
===============================================================================
Supports Multiple Simultaneous Device Connections across:
  1. USB Cable (Zero-Lag) : Persistent TCP_NODELAY multi-client server (port 8767)
  2. Wi-Fi (LAN)          : Low-latency UDP (port 8766) + Multi-Game Web UI (8765)
                            + Instant Scannable Wi-Fi QR Code (zero extra packages)
  3. Bluetooth            : Multi-client Native Windows RFCOMM server (channel 4)

Game Profiles (Dedicated 1-Click Switching Buttons in Receiver):
  - ETS2    : Truck steering, pedals, blinkers, engine, p-brake, retarder, gears
  - FIFA 22 : 8-way analog stick, pass, shoot, lob, through, sprint, finesse, skills
  - GTA V   : On-foot & driving (WASD, shoot/aim mouse clicks, enter car, jump, sprint)

Windows UI:
  - Native Windows 11 Acrylic Liquid Glass (dwmapi.dll) + layered frosted glass cards
  - 120Hz (8ms) butter-smooth spring-lerp telemetry, animated glass specular sheen,
    dynamic per-game ambient glow, and 100% responsive non-blocking buttons

Run:
    python win_controller_ets2.py
"""

from __future__ import annotations

import argparse
import ctypes
import json
import math
import os
import random
import shutil
import socket
import subprocess
import sys
import threading
import time
from datetime import datetime
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any, Callable, Optional

IS_WINDOWS = sys.platform == "win32"

try:
    import vgamepad as vg  # type: ignore

    HAS_VGAMEPAD = True
except Exception:
    vg = None
    HAS_VGAMEPAD = False

# ---------------------------------------------------------------------------
# Windows DirectInput Hardware ScanCodes + Mouse SendInput
# ---------------------------------------------------------------------------

INPUT_MOUSE = 0
INPUT_KEYBOARD = 1

MOUSEEVENTF_MOVE = 0x0001
MOUSEEVENTF_LEFTDOWN = 0x0002
MOUSEEVENTF_LEFTUP = 0x0004
MOUSEEVENTF_RIGHTDOWN = 0x0008
MOUSEEVENTF_RIGHTUP = 0x0010

KEYEVENTF_EXTENDEDKEY = 0x0001
KEYEVENTF_KEYUP = 0x0002
KEYEVENTF_SCANCODE = 0x0008

SCAN_CODES: dict[str, tuple[int, bool]] = {
    "esc": (0x01, False),
    "1": (0x02, False),
    "2": (0x03, False),
    "3": (0x04, False),
    "tab": (0x0F, False),
    "q": (0x10, False),
    "w": (0x11, False),
    "e": (0x12, False),
    "r": (0x13, False),
    "t": (0x14, False),
    "p": (0x19, False),
    "lbracket": (0x1A, False),
    "rbracket": (0x1B, False),
    "enter": (0x1C, False),
    "lctrl": (0x1D, False),
    "a": (0x1E, False),
    "s": (0x1F, False),
    "d": (0x20, False),
    "f": (0x21, False),
    "g": (0x22, False),
    "h": (0x23, False),
    "k": (0x25, False),
    "l": (0x26, False),
    "lshift": (0x2A, False),
    "z": (0x2C, False),
    "x": (0x2D, False),
    "c": (0x2E, False),
    "v": (0x2F, False),
    "b": (0x30, False),
    "n": (0x31, False),
    "m": (0x32, False),
    "space": (0x39, False),
    "capslock": (0x3A, False),
    "f3": (0x3D, False),
    "up": (0x48, True),
    "down": (0x50, True),
    "left": (0x4B, True),
    "right": (0x4D, True),
    "num8": (0x48, False),
    "num2": (0x50, False),
    "num4": (0x4B, False),
    "num5": (0x4C, False),
    "num6": (0x4D, False),
}

# Per-game keymaps
GAME_KEYMAPS: dict[str, dict[str, str]] = {
    "ets2": {
        "gas": "w",
        "brake": "s",
        "steer_left": "a",
        "steer_right": "d",
        "engine": "e",
        "handbrake": "space",
        "blinker_left": "lbracket",
        "blinker_right": "rbracket",
        "hazards": "f",
        "lights": "l",
        "highbeam": "k",
        "wipers": "p",
        "horn": "h",
        "airhorn": "n",
        "cruise": "c",
        "eng_brake": "b",
        "shift_up": "lshift",
        "shift_down": "lctrl",
        "trailer": "t",
        "cam_cabin": "1",
        "cam_chase": "2",
        "map": "m",
        "advisor": "f3",
        "pause": "esc",
    },
    "fifa22": {
        "pass": "s",
        "through": "w",
        "shoot": "d",
        "lob": "a",
        "sprint": "e",
        "chip": "q",
        "switch": "q",
        "finesse": "c",
        "jockey": "lshift",
        "pause": "esc",
        "select": "tab",
        "fake_shot": "d",
        "tactics_up": "1",
        "tactics_down": "2",
        "tactics_left": "3",
        "tactics_right": "4",
        "skill_up": "num8",
        "skill_down": "num2",
        "skill_left": "num4",
        "skill_right": "num6",
    },
    "gta5": {
        "gas": "w",
        "brake": "s",
        "steer_left": "a",
        "steer_right": "d",
        "sprint": "lshift",
        "jump": "space",
        "handbrake": "space",
        "enter_car": "f",
        "shoot": "mouse_left",
        "aim": "mouse_right",
        "reload": "r",
        "weapon": "tab",
        "cover": "q",
        "horn": "e",
        "camera": "v",
        "special": "capslock",
        "phone": "up",
        "duck": "lctrl",
        "headlights": "h",
        "gear_toggle": "g",
        "yaw_left": "q",
        "yaw_right": "e",
        "pitch_up": "num8",
        "pitch_down": "num5",
        "roll_left": "num4",
        "roll_right": "num6",
        "fire_weapon": "space",
        "pause": "esc",
    },
}

GAME_THEMES: dict[str, dict[str, str]] = {
    "ets2": {"title": "ETS2 TRUCK CAB", "accent": "#f59e0b", "orb1": "#2b1d0c", "orb2": "#0d233a"},
    "fifa22": {"title": "FIFA 22 • FC MOBILE", "accent": "#ef4444", "orb1": "#2b0a12", "orb2": "#08261d"},
    "gta5": {"title": "GTA V CONTROLLER", "accent": "#d946ef", "orb1": "#2b0f3a", "orb2": "#0b2a3d"},
}

if IS_WINDOWS:
    ULONG_PTR = ctypes.POINTER(ctypes.c_ulong)

    class MOUSEINPUT(ctypes.Structure):
        _fields_ = [
            ("dx", ctypes.c_long),
            ("dy", ctypes.c_long),
            ("mouseData", ctypes.c_ulong),
            ("dwFlags", ctypes.c_ulong),
            ("time", ctypes.c_ulong),
            ("dwExtraInfo", ULONG_PTR),
        ]

    class KEYBDINPUT(ctypes.Structure):
        _fields_ = [
            ("wVk", ctypes.c_ushort),
            ("wScan", ctypes.c_ushort),
            ("dwFlags", ctypes.c_ulong),
            ("time", ctypes.c_ulong),
            ("dwExtraInfo", ULONG_PTR),
        ]

    class HARDWAREINPUT(ctypes.Structure):
        _fields_ = [
            ("uMsg", ctypes.c_ulong),
            ("wParamL", ctypes.c_ushort),
            ("wParamH", ctypes.c_ushort),
        ]

    class _INPUT_UNION(ctypes.Union):
        _fields_ = [("mi", MOUSEINPUT), ("ki", KEYBDINPUT), ("hi", HARDWAREINPUT)]

    class INPUT(ctypes.Structure):
        _anonymous_ = ("_union",)
        _fields_ = [("type", ctypes.c_ulong), ("_union", _INPUT_UNION)]

    _send_input = ctypes.windll.user32.SendInput
    _send_input.argtypes = (ctypes.c_uint, ctypes.POINTER(INPUT), ctypes.c_int)
    _send_input.restype = ctypes.c_uint


# ---------------------------------------------------------------------------
# Multi-Device Connection Registry (USB + Wi-Fi + Bluetooth Simultaneously)
# ---------------------------------------------------------------------------


class DeviceRegistry:
    """Tracks multiple simultaneous connected phones across USB, Wi-Fi, and Bluetooth."""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._persistent: dict[str, dict[str, Any]] = {}  # key -> {source, label, connected_at}
        self._stateless: dict[str, dict[str, Any]] = {}   # key -> {source, label, last_seen}

    def add_persistent(self, dev_id: str, source: str, label: str) -> None:
        with self._lock:
            self._persistent[dev_id] = {"source": source, "label": label, "last_seen": time.monotonic()}

    def remove_persistent(self, dev_id: str) -> None:
        with self._lock:
            self._persistent.pop(dev_id, None)

    def touch_stateless(self, dev_id: str, source: str, label: str) -> None:
        with self._lock:
            self._stateless[dev_id] = {"source": source, "label": label, "last_seen": time.monotonic()}

    def list_active(self, ttl_sec: float = 15.0) -> list[dict[str, Any]]:
        now = time.monotonic()
        with self._lock:
            expired = [k for k, v in self._stateless.items() if now - v["last_seen"] > ttl_sec]
            for k in expired:
                self._stateless.pop(k, None)
            items = list(self._persistent.values()) + list(self._stateless.values())
            return items

    @property
    def active_count(self) -> int:
        return len(self.list_active())


# ---------------------------------------------------------------------------
# Multi-Game Input Driver (ETS2 + FIFA 22 + GTA V)
# ---------------------------------------------------------------------------


class MultiGameInputDriver:
    def __init__(self, logger: Optional[Callable[[str], None]] = None) -> None:
        self._log = logger or (lambda msg: None)
        self._lock = threading.Lock()
        self.profile = "ets2"        # "ets2", "fifa22", "gta5"
        self.mode = "keyboard"       # "keyboard" or "xbox360"
        self.drive_scheme = "wasd"   # "wasd" or "arrows"

        self._held_keys: set[str] = set()
        self.active_buttons: set[str] = set()
        self._held_dirs: set[str] = set()
        self._xbox_pads: dict[str, Any] = {}  # per-device virtual Xbox 360 controllers (up to 4)
        self._rumble_listeners: list[Callable[[str, int, int], None]] = []

        # Live telemetry for 120Hz UI
        self.steer_val: float = 0.0
        self.stick_y: float = 0.0
        self.gas_val: float = 0.0
        self.brake_val: float = 0.0
        self.active_source: str = "Standby"
        self.last_action: str = "Waiting for device..."
        self.last_packet_ts: float = 0.0

    def add_rumble_listener(self, cb: Callable[[str, int, int], None]) -> None:
        self._rumble_listeners.append(cb)

    def _get_xbox_pad(self, dev_id: str = "default") -> Any:
        if not HAS_VGAMEPAD:
            return None
        key = dev_id or "default"
        if key not in self._xbox_pads:
            if len(self._xbox_pads) >= 4:
                return next(iter(self._xbox_pads.values()))
            try:
                pad = vg.VX360Gamepad()
                def _on_vib(_client: Any, _target: Any, large_motor: int, small_motor: int, _led: int, _ud: Any) -> None:
                    if large_motor > 20 or small_motor > 20:
                        for cb in self._rumble_listeners:
                            try:
                                cb(key, int(large_motor), int(small_motor))
                            except Exception:
                                pass
                try:
                    pad.register_notification(callback_function=_on_vib)
                except Exception:
                    pass
                self._xbox_pads[key] = pad
                self._log(f"[Xbox360] Virtual Controller #{len(self._xbox_pads)} ready ({key})")
            except Exception as exc:
                self._log(f"[Xbox360] ViGEmBus error: {exc}")
                return None
        return self._xbox_pads[key]

    def set_profile(self, profile: str) -> str:
        p = profile.lower().strip()
        if p not in GAME_KEYMAPS:
            p = "ets2"
        with self._lock:
            self.release_all()
            self.profile = p
            self.drive_scheme = "arrows" if p == "fifa22" else "wasd"
            # Automatically switch FIFA 22 to native Xbox 360 / Steam Controller when vgamepad is installed
            if p == "fifa22" and HAS_VGAMEPAD:
                pad = self._get_xbox_pad("default")
                if pad is not None:
                    self.mode = "xbox360"
            self.last_action = f"Profile -> {GAME_THEMES[p]['title']} ({'Xbox 360' if self.mode == 'xbox360' else 'Keyboard'})"
            self._log(f"[Profile] Switched to {p.upper()} ({self.mode})")
        return p

    def set_mode(self, mode: str) -> tuple[bool, str]:
        with self._lock:
            self.release_all()
            if mode == "xbox360":
                if not HAS_VGAMEPAD:
                    return False, "Install vgamepad for Xbox/Steam mode"
                pad = self._get_xbox_pad("default")
                if pad is None:
                    return False, "ViGEmBus driver missing"
                self.mode = "xbox360"
                return True, "Xbox 360 / Steam"
            self.mode = "keyboard"
            return True, "Keyboard ScanCode"

    def set_drive_scheme(self, scheme: str) -> None:
        with self._lock:
            self.release_all()
            self.drive_scheme = "arrows" if scheme == "arrows" else "wasd"
            self._log(f"[Keys] Movement keys: {self.drive_scheme.upper()}")

    def move_mouse(self, dx: float, dy: float, dev_id: str = "default") -> None:
        if self.mode == "xbox360":
            pad = self._get_xbox_pad(dev_id)
            if pad is not None:
                rx = max(-1.0, min(1.0, dx / 22.0))
                ry = max(-1.0, min(1.0, -dy / 22.0))
                pad.right_joystick_float(x_value_float=rx, y_value_float=ry)
                pad.update()
                return
        if not IS_WINDOWS:
            return
        inp = INPUT(type=INPUT_MOUSE, mi=MOUSEINPUT(int(dx), int(dy), 0, MOUSEEVENTF_MOVE, 0, None))
        _send_input(1, ctypes.byref(inp), ctypes.sizeof(INPUT))

    def _send_input_key(self, key_name: str, pressed: bool) -> None:
        if not IS_WINDOWS:
            return
        if key_name == "mouse_left":
            flag = MOUSEEVENTF_LEFTDOWN if pressed else MOUSEEVENTF_LEFTUP
            inp = INPUT(type=INPUT_MOUSE, mi=MOUSEINPUT(0, 0, 0, flag, 0, None))
            _send_input(1, ctypes.byref(inp), ctypes.sizeof(INPUT))
            return
        if key_name == "mouse_right":
            flag = MOUSEEVENTF_RIGHTDOWN if pressed else MOUSEEVENTF_RIGHTUP
            inp = INPUT(type=INPUT_MOUSE, mi=MOUSEINPUT(0, 0, 0, flag, 0, None))
            _send_input(1, ctypes.byref(inp), ctypes.sizeof(INPUT))
            return

        entry = SCAN_CODES.get(key_name.lower())
        if not entry:
            return
        scancode, extended = entry
        flags = KEYEVENTF_SCANCODE
        if extended:
            flags |= KEYEVENTF_EXTENDEDKEY
        if not pressed:
            flags |= KEYEVENTF_KEYUP
        inp = INPUT(
            type=INPUT_KEYBOARD,
            ki=KEYBDINPUT(wVk=0, wScan=scancode, dwFlags=flags, time=0, dwExtraInfo=None),
        )
        _send_input(1, ctypes.byref(inp), ctypes.sizeof(INPUT))

    def _set_key_state(self, key_name: str, pressed: bool) -> None:
        if pressed and key_name not in self._held_keys:
            self._held_keys.add(key_name)
            self._send_input_key(key_name, True)
        elif not pressed and key_name in self._held_keys:
            self._held_keys.discard(key_name)
            self._send_input_key(key_name, False)

    def _dir_key(self, role: str) -> str:
        if self.drive_scheme == "arrows":
            return {"up": "up", "down": "down", "left": "left", "right": "right"}[role]
        return {"up": "w", "down": "s", "left": "a", "right": "d"}[role]

    def _xbox_fifa_button(self, pad: Any, btn: str, pressed: bool) -> bool:
        if not HAS_VGAMEPAD or vg is None:
            return False
        xb = vg.XUSB_BUTTON
        btn_map = {
            "pass": xb.XUSB_GAMEPAD_A,
            "shoot": xb.XUSB_GAMEPAD_B,
            "lob": xb.XUSB_GAMEPAD_X,
            "through": xb.XUSB_GAMEPAD_Y,
            "chip": xb.XUSB_GAMEPAD_LEFT_SHOULDER,
            "switch": xb.XUSB_GAMEPAD_LEFT_SHOULDER,
            "finesse": xb.XUSB_GAMEPAD_RIGHT_SHOULDER,
            "pause": xb.XUSB_GAMEPAD_START,
            "select": xb.XUSB_GAMEPAD_BACK,
            "tactics_up": xb.XUSB_GAMEPAD_DPAD_UP,
            "tactics_down": xb.XUSB_GAMEPAD_DPAD_DOWN,
            "tactics_left": xb.XUSB_GAMEPAD_DPAD_LEFT,
            "tactics_right": xb.XUSB_GAMEPAD_DPAD_RIGHT,
        }
        if btn == "jockey":
            pad.left_trigger_float(1.0 if pressed else 0.0)
            pad.update()
            return True
        if btn == "sprint":
            pad.right_trigger_float(1.0 if pressed else 0.0)
            pad.update()
            return True
        if btn == "fake_shot" and pressed:
            pad.press_button(xb.XUSB_GAMEPAD_B)
            pad.update()
            time.sleep(0.03)
            pad.release_button(xb.XUSB_GAMEPAD_B)
            pad.press_button(xb.XUSB_GAMEPAD_A)
            pad.update()
            time.sleep(0.03)
            pad.release_button(xb.XUSB_GAMEPAD_A)
            pad.update()
            return True
        if btn in ("skill_up", "skill_down", "skill_left", "skill_right"):
            rx, ry = 0.0, 0.0
            if pressed:
                if btn == "skill_up": ry = 1.0
                elif btn == "skill_down": ry = -1.0
                elif btn == "skill_left": rx = -1.0
                elif btn == "skill_right": rx = 1.0
            pad.right_joystick_float(x_value_float=rx, y_value_float=ry)
            pad.update()
            return True
        code = btn_map.get(btn)
        if code is not None:
            if pressed:
                pad.press_button(code)
            else:
                pad.release_button(code)
            pad.update()
            return True
        return False

    def set_steering(self, value: float, dev_id: str = "default") -> None:
        val = max(-1.0, min(1.0, float(value)))
        with self._lock:
            self.steer_val = val
            if self.mode == "xbox360":
                pad = self._get_xbox_pad(dev_id)
                if pad is not None:
                    pad.left_joystick_float(x_value_float=val, y_value_float=-self.stick_y)
                    pad.update()
                    return
            dz = 0.14
            self._set_key_state(self._dir_key("left"), val < -dz)
            self._set_key_state(self._dir_key("right"), val > dz)

    def set_stick(self, x: float, y: float, dev_id: str = "default") -> None:
        x = max(-1.0, min(1.0, float(x)))
        y = max(-1.0, min(1.0, float(y)))
        with self._lock:
            self.steer_val = x
            self.stick_y = y
            if self.mode == "xbox360":
                pad = self._get_xbox_pad(dev_id)
                if pad is not None:
                    pad.left_joystick_float(x_value_float=x, y_value_float=-y)
                    pad.update()
                    return
            dz = 0.24
            self._set_key_state(self._dir_key("left"), x < -dz)
            self._set_key_state(self._dir_key("right"), x > dz)
            self._set_key_state(self._dir_key("up"), y < -dz)
            self._set_key_state(self._dir_key("down"), y > dz)

    def set_pedal(self, pedal: str, value: float, dev_id: str = "default") -> None:
        val = max(0.0, min(1.0, float(value)))
        with self._lock:
            if pedal == "gas":
                self.gas_val = val
            else:
                self.brake_val = val
            if self.mode == "xbox360":
                pad = self._get_xbox_pad(dev_id)
                if pad is not None:
                    if pedal == "gas":
                        pad.right_trigger_float(val)
                    else:
                        pad.left_trigger_float(val)
                    pad.update()
                    return
            role = "up" if pedal == "gas" else "down"
            self._set_key_state(self._dir_key(role), val > 0.1)

    def set_button(self, name: str, pressed: bool, dev_id: str = "default") -> bool:
        btn = name.lower().strip()
        if btn in ("gas", "brake") and self.profile in ("ets2", "gta5"):
            self.set_pedal(btn, 1.0 if pressed else 0.0, dev_id)
            return True
        with self._lock:
            if pressed:
                self.active_buttons.add(btn)
            else:
                self.active_buttons.discard(btn)
            if self.mode == "xbox360" and self.profile == "fifa22":
                pad = self._get_xbox_pad(dev_id)
                if pad is not None and self._xbox_fifa_button(pad, btn, pressed):
                    return True
            keymap = GAME_KEYMAPS.get(self.profile, GAME_KEYMAPS["ets2"])
            key_name = keymap.get(btn)
            if not key_name:
                return False
            self._set_key_state(key_name, pressed)
            return True

    def tap_button(self, name: str, dev_id: str = "default") -> bool:
        btn = name.lower().strip()
        if self.mode == "xbox360" and self.profile == "fifa22":
            pad = self._get_xbox_pad(dev_id)
            if pad is not None and self._xbox_fifa_button(pad, btn, True):
                if btn != "fake_shot":
                    time.sleep(0.035)
                    self._xbox_fifa_button(pad, btn, False)
                return True
        keymap = GAME_KEYMAPS.get(self.profile, GAME_KEYMAPS["ets2"])
        key_name = keymap.get(btn)
        if not key_name:
            return False
        with self._lock:
            self._send_input_key(key_name, True)
            time.sleep(0.03)
            self._send_input_key(key_name, False)
        return True

    def release_all(self) -> None:
        for k in list(self._held_keys):
            self._send_input_key(k, False)
        self._held_keys.clear()
        self.active_buttons.clear()
        self._held_dirs.clear()
        self.steer_val = 0.0
        self.stick_y = 0.0
        self.gas_val = 0.0
        self.brake_val = 0.0
        for pad in self._xbox_pads.values():
            try:
                pad.reset()
                pad.update()
            except Exception:
                pass


# Backwards-compatible alias
Ets2InputDriver = MultiGameInputDriver


class MultiGameDispatcher:
    def __init__(
        self,
        driver: MultiGameInputDriver,
        registry: DeviceRegistry,
        pin: str = "",
        logger: Optional[Callable[[str], None]] = None,
    ) -> None:
        self.driver = driver
        self.registry = registry
        self.pin = pin.strip()
        self._log = logger or (lambda msg: None)

    def check_pin(self, supplied: str) -> bool:
        return (not self.pin) or (supplied.strip() == self.pin)

    def execute(self, payload: dict[str, Any], source: str = "Wi-Fi", dev_id: str = "web") -> tuple[bool, str]:
        self.driver.active_source = source
        self.driver.last_packet_ts = time.monotonic()
        if source.startswith("Wi-Fi"):
            self.registry.touch_stateless(dev_id, source, dev_id)

        cmd = str(payload.get("cmd", "")).lower().strip()
        if cmd == "profile":
            p = self.driver.set_profile(str(payload.get("value", "ets2")))
            return True, p
        if cmd == "hello":
            self.driver.last_action = f"Joined: {dev_id} ({source})"
            return True, "ok"
        if cmd == "mode":
            ok, msg = self.driver.set_mode(str(payload.get("value", "keyboard")))
            return ok, msg
        if cmd == "mouse_move":
            self.driver.move_mouse(float(payload.get("dx", 0.0)), float(payload.get("dy", 0.0)), dev_id)
            return True, "ok"
        if cmd == "steer":
            self.driver.set_steering(float(payload.get("value", 0.0)), dev_id)
            return True, "ok"
        if cmd == "stick":
            self.driver.set_stick(float(payload.get("x", 0.0)), float(payload.get("y", 0.0)), dev_id)
            return True, "ok"
        if cmd == "pedal":
            which = str(payload.get("which", "gas")).lower()
            if which not in ("gas", "brake"):
                return False, f"Unknown pedal: {which}"
            self.driver.set_pedal(which, float(payload.get("value", 0.0)), dev_id)
            return True, "ok"
        if cmd == "btn":
            name = str(payload.get("name", ""))
            down = bool(payload.get("down", False))
            ok = self.driver.set_button(name, down, dev_id)
            if ok and down:
                self.driver.last_action = f"{self.driver.profile.upper()}: {name.upper()} ({source})"
                self._log(f"[{source}] {self.driver.profile.upper()} {name.upper()} ON")
            return ok, "ok" if ok else f"Unknown button: {name}"
        if cmd == "tap":
            name = str(payload.get("name", ""))
            ok = self.driver.tap_button(name)
            if ok:
                self.driver.last_action = f"{self.driver.profile.upper()}: {name.upper()} ({source})"
                self._log(f"[{source}] {self.driver.profile.upper()} {name.upper()}")
            return ok, "ok" if ok else f"Unknown button: {name}"
        if cmd == "release_all":
            self.driver.release_all()
            return True, "ok"
        return False, f"Unknown command: {cmd}"


# Backwards-compatible alias
Ets2Dispatcher = MultiGameDispatcher


# ---------------------------------------------------------------------------
# Multi-Game Web Controller (ETS2 + FIFA 22 + GTA V - Auto-PIN via QR)
# ---------------------------------------------------------------------------

MULTI_GAME_WEB_HTML = r"""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
<title>WinController Multi-Game Pad</title>
<style>
  :root { --bg:#070b14; --panel:rgba(20,30,48,0.86); --panel-2:#1e293b; --accent:#f59e0b; --green:#22c55e; --red:#ef4444; --text:#f8fafc; --border:rgba(255,255,255,0.12); }
  * { box-sizing:border-box; user-select:none; -webkit-user-select:none; touch-action:none; }
  html, body { margin:0; padding:0; width:100%; height:100%; overflow:hidden; background:var(--bg); color:var(--text); font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif; }
  .wrap { display:flex; flex-direction:column; width:100vw; height:100dvh; padding:8px 12px; gap:8px; }
  .top { display:flex; align-items:center; justify-content:space-between; background:var(--panel); border:1px solid var(--border); border-radius:14px; padding:6px 12px; }
  .tabs { display:flex; gap:6px; }
  .tab { padding:6px 12px; border-radius:10px; border:1px solid var(--border); background:var(--panel-2); color:#cbd5e1; font-weight:800; font-size:11px; }
  .tab.active { background:var(--accent); color:#070b14; border-color:var(--accent); }
  .screen { display:none; flex:1; grid-template-columns:1.2fr 1.2fr 1fr; gap:10px; min-height:0; }
  .screen.active { display:grid; }
  .box { background:var(--panel); border:1px solid var(--border); border-radius:16px; padding:10px; display:flex; flex-direction:column; justify-content:space-between; }
  .grid { display:grid; grid-template-columns:repeat(3,1fr); gap:6px; flex:1; }
  .grid-2 { display:grid; grid-template-columns:1fr 1fr; gap:6px; flex:1; }
  .sw { border-radius:12px; border:1px solid var(--border); background:var(--panel-2); color:var(--text); font-weight:800; font-size:11px; display:flex; align-items:center; justify-content:center; text-align:center; }
  .sw.green { background:#14532d; } .sw.red { background:#7f1d1d; } .sw.amber { background:#78350f; } .sw.purple { background:#581c87; }
  .stick-zone { flex:1; display:flex; align-items:center; justify-content:center; }
  .stick { width:164px; height:164px; border-radius:50%; background:rgba(15,23,42,0.9); border:2px solid #38bdf8; position:relative; }
  .knob { width:62px; height:62px; border-radius:50%; background:radial-gradient(#38bdf8,#1d4ed8); position:absolute; left:50%; top:50%; transform:translate(-50%,-50%); }
  .pedals { flex:1; display:grid; grid-template-columns:1fr 1fr; gap:8px; margin-top:6px; }
  .pedal { border-radius:14px; border:2px solid var(--border); display:flex; align-items:flex-end; justify-content:center; padding-bottom:14px; font-weight:900; font-size:14px; background:linear-gradient(180deg,#475569,#1e293b); }
  .pedal-brake { border-color:var(--red); } .pedal-gas { border-color:var(--green); }
</style>
</head>
<body>
<div class="wrap">
  <div class="top">
    <div class="tabs">
      <button class="tab active" id="t-ets2" onclick="switchGame('ets2')">ETS2</button>
      <button class="tab" id="t-fifa22" onclick="switchGame('fifa22')">FIFA 22</button>
      <button class="tab" id="t-gta5" onclick="switchGame('gta5')">GTA V</button>
    </div>
    <button class="tab" data-tap="pause">ESC</button>
  </div>

  <!-- ETS2 -->
  <div class="screen active" id="s-ets2">
    <div class="box">
      <div class="stick-zone"><div class="stick" id="ets2Stick"><div class="knob" id="ets2Knob"></div></div></div>
      <div style="display:grid;grid-template-columns:1fr 1fr 1fr;gap:6px;height:40px;">
        <div class="sw" data-tap="blinker_left">&#9664; L</div>
        <div class="sw red" data-tap="hazards">HAZ</div>
        <div class="sw" data-tap="blinker_right">R &#9654;</div>
      </div>
    </div>
    <div class="box"><div class="grid">
      <div class="sw green" data-tap="engine">ENGINE</div><div class="sw red" data-tap="handbrake">P-BRAKE</div><div class="sw" data-tap="cruise">CRUISE</div>
      <div class="sw" data-tap="lights">LIGHTS</div><div class="sw" data-tap="highbeam">HI-BEAM</div><div class="sw" data-tap="wipers">WIPERS</div>
      <div class="sw amber" data-hold="horn">HORN</div><div class="sw" data-hold="eng_brake">RETARDER</div><div class="sw" data-tap="trailer">TRAILER</div>
    </div></div>
    <div class="box">
      <div style="display:grid;grid-template-columns:1fr 1fr;gap:6px;height:40px;">
        <div class="sw" data-tap="shift_down">GEAR -</div><div class="sw" data-tap="shift_up">GEAR +</div>
      </div>
      <div class="pedals">
        <div class="pedal pedal-brake" data-hold="brake">BRAKE</div>
        <div class="pedal pedal-gas" data-hold="gas">GAS</div>
      </div>
    </div>
  </div>

  <!-- FIFA 22 (FC Mobile Black & Red Glass) -->
  <div class="screen" id="s-fifa22">
    <div class="box"><div class="stick-zone"><div class="stick" id="fifaStick" style="border-color:#ef4444;"><div class="knob" id="fifaKnob" style="background:radial-gradient(#ef4444,#7f1d1d);"></div></div></div></div>
    <div class="box"><div class="grid-2">
      <div class="sw" data-hold="jockey">L2 JOCKEY</div><div class="sw" data-hold="chip">L1 CHIP</div>
      <div class="sw red" data-hold="finesse">R1 FINESSE</div><div class="sw" data-hold="skill_up">SKILL ▲</div>
    </div></div>
    <div class="box" style="justify-content:center;gap:10px;">
      <div style="display:flex;justify-content:center;gap:14px;">
        <div class="sw" data-hold="through" style="width:70px;height:70px;border-radius:50%;border:2px solid #f59e0b;background:#1a0c10;">THRU</div>
        <div class="sw red" data-hold="shoot" style="width:78px;height:78px;border-radius:50%;border:2px solid #fecaca;background:#dc2626;">SHOOT</div>
      </div>
      <div style="display:flex;justify-content:center;gap:10px;">
        <div class="sw" data-hold="lob" style="width:66px;height:66px;border-radius:50%;border:2px solid #3b82f6;background:#1a0c10;">LOB</div>
        <div class="sw" data-hold="pass" style="width:74px;height:74px;border-radius:50%;border:2px solid #22c55e;background:#1a0c10;">PASS</div>
        <div class="sw red" data-hold="sprint" style="width:82px;height:82px;border-radius:50%;border:2px solid #fca5a5;background:#991b1b;">SPRINT</div>
      </div>
    </div>
  </div>

  <!-- GTA V -->
  <div class="screen" id="s-gta5">
    <div class="box"><div class="stick-zone"><div class="stick" id="gtaStick"><div class="knob" id="gtaKnob"></div></div></div></div>
    <div class="box"><div class="grid">
      <div class="sw purple" data-tap="enter_car">CAR (F)</div><div class="sw" data-tap="reload">RELOAD</div><div class="sw" data-hold="weapon">WEAPON</div>
      <div class="sw" data-tap="cover">COVER</div><div class="sw" data-hold="horn">HORN</div><div class="sw" data-tap="camera">CAM (V)</div>
      <div class="sw" data-tap="phone">PHONE</div><div class="sw" data-tap="special">SPECIAL</div><div class="sw" data-hold="duck">CROUCH</div>
    </div></div>
    <div class="box"><div class="grid-2">
      <div class="sw" data-hold="aim">AIM (RMB)</div><div class="sw red" data-hold="shoot">FIRE (LMB)</div>
      <div class="sw amber" data-hold="sprint">SPRINT</div><div class="sw green" data-hold="jump">JUMP / BRK</div>
    </div></div>
  </div>
</div>
<script>
  const urlPin = new URLSearchParams(location.search).get("pin");
  if (urlPin) localStorage.setItem("wc_pin", urlPin);
  const pin = urlPin || localStorage.getItem("wc_pin") || "";
  const devId = "web-" + (localStorage.getItem("wc_dev") || (() => { const id = Math.random().toString(36).slice(2,7); localStorage.setItem("wc_dev", id); return id; })());

  function send(p){
    p.dev_id = devId;
    fetch("/api/ets2",{method:"POST",headers:{"Content-Type":"application/json","X-Pin":pin},body:JSON.stringify(p),keepalive:true}).catch(()=>{});
  }
  function switchGame(g){
    document.querySelectorAll(".screen").forEach(s=>s.classList.remove("active"));
    document.querySelectorAll(".tab[id^='t-']").forEach(t=>t.classList.remove("active"));
    document.getElementById("s-"+g).classList.add("active");
    document.getElementById("t-"+g).classList.add("active");
    send({cmd:"profile",value:g});
  }
  document.querySelectorAll("[data-tap]").forEach(el=>el.addEventListener("touchstart",e=>{e.preventDefault();send({cmd:"tap",name:el.dataset.tap});},{passive:false}));
  document.querySelectorAll("[data-hold]").forEach(el=>{
    el.addEventListener("touchstart",e=>{e.preventDefault();send({cmd:"btn",name:el.dataset.hold,down:true});},{passive:false});
    const up=e=>{e.preventDefault();send({cmd:"btn",name:el.dataset.hold,down:false});};
    el.addEventListener("touchend",up,{passive:false}); el.addEventListener("touchcancel",up,{passive:false});
  });
  function bindStick(baseId, knobId, steerOnly){
    const base=document.getElementById(baseId), knob=document.getElementById(knobId);
    let tid=null;
    const upd=(cx,cy)=>{
      const r=base.getBoundingClientRect(), mx=r.width/2-26;
      let dx=cx-(r.left+r.width/2), dy=steerOnly?0:cy-(r.top+r.height/2);
      const d=Math.hypot(dx,dy); if(d>mx){dx=dx/d*mx; dy=dy/d*mx;}
      knob.style.transform=`translate(calc(-50% + ${dx}px), calc(-50% + ${dy}px))`;
      if(steerOnly) send({cmd:"steer",value:dx/mx}); else send({cmd:"stick",x:dx/mx,y:dy/mx});
    };
    base.addEventListener("touchstart",e=>{e.preventDefault();if(tid===null){tid=e.changedTouches[0].identifier;upd(e.changedTouches[0].clientX,e.changedTouches[0].clientY);}},{passive:false});
    base.addEventListener("touchmove",e=>{e.preventDefault();for(const t of e.changedTouches)if(t.identifier===tid)upd(t.clientX,t.clientY);},{passive:false});
    const rst=()=>{tid=null;knob.style.transform="translate(-50%,-50%)";if(steerOnly)send({cmd:"steer",value:0});else send({cmd:"stick",x:0,y:0});};
    base.addEventListener("touchend",rst); base.addEventListener("touchcancel",rst);
  }
  bindStick("ets2Stick","ets2Knob",true);
  bindStick("fifaStick","fifaKnob",false);
  bindStick("gtaStick","gtaKnob",false);
</script>
</body>
</html>
"""


# ---------------------------------------------------------------------------
# Transports: Multi-Client Wi-Fi, Multi-Client USB TCP, Multi-Client Bluetooth
# ---------------------------------------------------------------------------


def get_local_ip() -> str:
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("8.8.8.8", 80))
            return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"


class WifiEts2Server:
    def __init__(self, dispatcher: MultiGameDispatcher, http_port: int = 8765, udp_port: int = 8766, logger: Optional[Callable[[str], None]] = None) -> None:
        self.dispatcher = dispatcher
        self.http_port = http_port
        self.udp_port = udp_port
        self._log = logger or (lambda msg: None)
        self._httpd: Optional[ThreadingHTTPServer] = None
        self._udp_sock: Optional[socket.socket] = None
        self._udp_running = False

    def start(self) -> tuple[bool, str]:
        if self._httpd is not None:
            return True, f"{get_local_ip()}:{self.http_port}"
        dispatcher = self.dispatcher

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, format: str, *args: Any) -> None:  # noqa: A002
                return

            def _send_json(self, code: int, data: dict[str, Any]) -> None:
                body = json.dumps(data).encode("utf-8")
                self.send_response(code)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def do_GET(self) -> None:  # noqa: N802
                path = self.path.split("?")[0]
                if path in ("/", "/index.html"):
                    body = MULTI_GAME_WEB_HTML.encode("utf-8")
                    self.send_response(HTTPStatus.OK)
                    self.send_header("Content-Type", "text/html; charset=utf-8")
                    self.send_header("Content-Length", str(len(body)))
                    self.end_headers()
                    self.wfile.write(body)
                elif path == "/api/ping":
                    self._send_json(HTTPStatus.OK, {"ok": True, "profile": dispatcher.driver.profile, "pin_required": bool(dispatcher.pin)})
                else:
                    self._send_json(HTTPStatus.NOT_FOUND, {"ok": False})

            def do_POST(self) -> None:  # noqa: N802
                if self.path not in ("/api/ets2", "/api/cmd", "/api/gamepad"):
                    self._send_json(HTTPStatus.NOT_FOUND, {"ok": False})
                    return
                length = int(self.headers.get("Content-Length", "0"))
                raw = self.rfile.read(min(length, 16384))
                try:
                    payload = json.loads(raw.decode("utf-8"))
                except Exception:
                    self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False})
                    return
                supplied = self.headers.get("X-Pin") or str(payload.get("pin", ""))
                if not dispatcher.check_pin(supplied):
                    self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": "Invalid PIN"})
                    return
                dev_id = str(payload.get("dev_id") or self.client_address[0])
                ok, msg = dispatcher.execute(payload, source="Wi-Fi Web", dev_id=f"web:{dev_id}")
                self._send_json(HTTPStatus.OK if ok else HTTPStatus.BAD_REQUEST, {"ok": ok, "message": msg})

        try:
            self._httpd = ThreadingHTTPServer(("0.0.0.0", self.http_port), Handler)
            threading.Thread(target=self._httpd.serve_forever, daemon=True).start()
        except OSError as exc:
            return False, f"HTTP failed: {exc}"

        try:
            sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            sock.bind(("0.0.0.0", self.udp_port))
            sock.settimeout(1.0)
            self._udp_sock = sock
            self._udp_running = True
            threading.Thread(target=self._udp_loop, daemon=True).start()
        except OSError as exc:
            self._log(f"[Wi-Fi UDP] Bind error: {exc}")

        info = f"{get_local_ip()}:{self.http_port}"
        self._log(f"[Wi-Fi] Multi-device ready at http://{info} (UDP {self.udp_port})")
        return True, info

    def _udp_loop(self) -> None:
        assert self._udp_sock is not None
        while self._udp_running:
            try:
                data, addr = self._udp_sock.recvfrom(2048)
            except socket.timeout:
                continue
            except OSError:
                break
            try:
                payload = json.loads(data.decode("utf-8"))
                if self.dispatcher.check_pin(str(payload.get("pin", ""))):
                    dev_tag = str(payload.get("dev_id") or addr[0]); self.dispatcher.execute(payload, source="Wi-Fi UDP", dev_id=f"udp:{dev_tag}")
            except Exception:
                continue

    def stop(self) -> None:
        self._udp_running = False
        if self._udp_sock is not None:
            try:
                self._udp_sock.close()
            except OSError:
                pass
            self._udp_sock = None
        if self._httpd is not None:
            self._httpd.shutdown()
            self._httpd.server_close()
            self._httpd = None


def find_adb_executable() -> Optional[str]:
    found = shutil.which("adb")
    if found:
        return found
    if IS_WINDOWS:
        local = os.environ.get("LOCALAPPDATA", "")
        candidate = os.path.join(local, "Android", "Sdk", "platform-tools", "adb.exe")
        if os.path.isfile(candidate):
            return candidate
    return None


def setup_adb_usb_bridge(tcp_port: int = 8767, http_port: int = 8765) -> tuple[bool, str]:
    adb = find_adb_executable()
    if not adb:
        return False, "adb.exe not found (install Platform-Tools)"
    try:
        r1 = subprocess.run([adb, "reverse", f"tcp:{tcp_port}", f"tcp:{tcp_port}"], capture_output=True, text=True, timeout=6)
        subprocess.run([adb, "reverse", f"tcp:{http_port}", f"tcp:{http_port}"], capture_output=True, text=True, timeout=6)
        if r1.returncode == 0:
            return True, f"USB Bridge Active (Port {tcp_port})"
        err = (r1.stderr or r1.stdout or "No USB device").strip()
        return False, err[:48]
    except Exception as exc:
        return False, str(exc)[:48]


class UsbTcpServer:
    """Multi-client zero-lag TCP_NODELAY server for multiple USB phones."""

    def __init__(self, dispatcher: MultiGameDispatcher, port: int = 8767, logger: Optional[Callable[[str], None]] = None) -> None:
        self.dispatcher = dispatcher
        self.port = port
        self._log = logger or (lambda msg: None)
        self._sock: Optional[socket.socket] = None
        self._running = False

    def start(self) -> tuple[bool, str]:
        if self._running:
            return True, f"Port {self.port} Ready"
        try:
            sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            sock.bind(("0.0.0.0", self.port))
            sock.listen(6)
            sock.settimeout(1.0)
        except OSError as exc:
            return False, str(exc)
        self._sock = sock
        self._running = True
        threading.Thread(target=self._accept_loop, daemon=True).start()
        self._log(f"[USB] Multi-device listening on port {self.port}")
        return True, f"Port {self.port} Ready"

    def _accept_loop(self) -> None:
        assert self._sock is not None
        while self._running:
            try:
                client, addr = self._sock.accept()
            except socket.timeout:
                continue
            except OSError:
                break
            try:
                client.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            except OSError:
                pass
            dev_id = f"usb:{addr[0]}:{addr[1]}"
            self.dispatcher.registry.add_persistent(dev_id, "USB", f"USB #{addr[1] % 100}")
            self._log(f"[USB] Device connected ({dev_id})")
            threading.Thread(target=self._handle_client, args=(client, dev_id), daemon=True).start()

    def _handle_client(self, client: socket.socket, dev_id: str) -> None:
        buf = ""
        try:
            while self._running:
                chunk = client.recv(2048)
                if not chunk:
                    break
                buf += chunk.decode("utf-8", errors="ignore")
                while "\n" in buf:
                    line, buf = buf.split("\n", 1)
                    line = line.strip()
                    if not line:
                        continue
                    try:
                        self.dispatcher.execute(json.loads(line), source="USB", dev_id=dev_id)
                    except json.JSONDecodeError:
                        continue
        except OSError:
            pass
        finally:
            try:
                client.close()
            except OSError:
                pass
            self.dispatcher.registry.remove_persistent(dev_id)
            if self.dispatcher.registry.active_count == 0:
                self.dispatcher.driver.release_all()
            self._log(f"[USB] Disconnected ({dev_id})")

    def stop(self) -> None:
        self._running = False
        if self._sock is not None:
            try:
                self._sock.close()
            except OSError:
                pass
            self._sock = None


class BluetoothEts2Server:
    """Multi-client Bluetooth RFCOMM server (supports up to 4 concurrent devices)."""

    def __init__(self, dispatcher: MultiGameDispatcher, channel: int = 4, logger: Optional[Callable[[str], None]] = None) -> None:
        self.dispatcher = dispatcher
        self.channel = channel
        self._log = logger or (lambda msg: None)
        self._sock: Optional[socket.socket] = None
        self._running = False

    def start(self) -> tuple[bool, str]:
        if self._running:
            return True, f"Channel {self.channel} Ready"
        if not hasattr(socket, "AF_BLUETOOTH"):
            return False, "Unavailable"
        try:
            sock = socket.socket(socket.AF_BLUETOOTH, socket.SOCK_STREAM, socket.BTPROTO_RFCOMM)
            sock.bind((socket.BDADDR_ANY, self.channel))
            sock.listen(4)
            sock.settimeout(1.0)
        except OSError:
            return False, "Turn ON PC Bluetooth"
        self._sock = sock
        self._running = True
        threading.Thread(target=self._accept_loop, daemon=True).start()
        self._log(f"[Bluetooth] Multi-device listening on channel {self.channel}")
        return True, f"Channel {self.channel} Ready"

    def _accept_loop(self) -> None:
        assert self._sock is not None
        while self._running:
            try:
                client, addr = self._sock.accept()
            except socket.timeout:
                continue
            except OSError:
                break
            dev_id = f"bt:{addr}"
            self.dispatcher.registry.add_persistent(dev_id, "Bluetooth", f"BT {str(addr)[:8]}")
            self._log(f"[Bluetooth] Connected: {addr}")
            threading.Thread(target=self._handle_client, args=(client, dev_id), daemon=True).start()

    def _handle_client(self, client: socket.socket, dev_id: str) -> None:
        buf = ""
        try:
            while self._running:
                chunk = client.recv(1024)
                if not chunk:
                    break
                buf += chunk.decode("utf-8", errors="ignore")
                while "\n" in buf:
                    line, buf = buf.split("\n", 1)
                    line = line.strip()
                    if not line:
                        continue
                    try:
                        self.dispatcher.execute(json.loads(line), source="Bluetooth", dev_id=dev_id)
                    except json.JSONDecodeError:
                        continue
        except OSError:
            pass
        finally:
            try:
                client.close()
            except OSError:
                pass
            self.dispatcher.registry.remove_persistent(dev_id)
            if self.dispatcher.registry.active_count == 0:
                self.dispatcher.driver.release_all()
            self._log(f"[Bluetooth] Disconnected ({dev_id})")

    def stop(self) -> None:
        self._running = False
        if self._sock is not None:
            try:
                self._sock.close()
            except OSError:
                pass
            self._sock = None


# ---------------------------------------------------------------------------
# Pure-Python Verified QR Code Encoder (Zero External Dependencies)
# ---------------------------------------------------------------------------


def make_qr_matrix(text: str) -> list[list[bool]]:
    """Pure-Python QR Code encoder (Version 3, 29x29, ECC-L, up to 53 bytes)."""
    data = text.encode("utf-8")[:53]
    size = 29
    bits: list[int] = [0, 1, 0, 0]
    for i in range(7, -1, -1):
        bits.append((len(data) >> i) & 1)
    for b in data:
        for i in range(7, -1, -1):
            bits.append((b >> i) & 1)
    bits.extend([0] * min(4, 55 * 8 - len(bits)))
    while len(bits) % 8 != 0:
        bits.append(0)
    codewords = [int("".join(str(b) for b in bits[i : i + 8]), 2) for i in range(0, len(bits), 8)]
    pad_bytes = [0xEC, 0x11]
    p_idx = 0
    while len(codewords) < 55:
        codewords.append(pad_bytes[p_idx % 2])
        p_idx += 1

    def gf_mul(a: int, b: int) -> int:
        res = 0
        while b:
            if b & 1:
                res ^= a
            a <<= 1
            if a & 0x100:
                a ^= 0x11D
            b >>= 1
        return res

    gen = [1]
    root_val = 1
    for _ in range(15):
        nxt = [0] * (len(gen) + 1)
        for i, g in enumerate(gen):
            nxt[i] ^= g
            nxt[i + 1] ^= gf_mul(g, root_val)
        gen = nxt
        root_val = gf_mul(root_val, 2)

    rem = list(codewords) + [0] * 15
    for i in range(55):
        coef = rem[i]
        if coef:
            for j in range(1, 16):
                rem[i + j] ^= gf_mul(gen[j], coef)
    all_cw = codewords + rem[55:]

    mat: list[list[int]] = [[0] * size for _ in range(size)]
    is_func = [[False] * size for _ in range(size)]

    def set_func(r: int, c: int, val: int) -> None:
        if 0 <= r < size and 0 <= c < size:
            mat[r][c] = val
            is_func[r][c] = True

    for fr, fc in [(0, 0), (0, size - 7), (size - 7, 0)]:
        for dr in range(-1, 8):
            for dc in range(-1, 8):
                r, c = fr + dr, fc + dc
                if 0 <= r < size and 0 <= c < size:
                    in_outer = 0 <= dr <= 6 and 0 <= dc <= 6
                    on_border = dr in (0, 6) or dc in (0, 6)
                    in_center = 2 <= dr <= 4 and 2 <= dc <= 4
                    set_func(r, c, 1 if (in_outer and (on_border or in_center)) else 0)

    for dr in range(-2, 3):
        for dc in range(-2, 3):
            set_func(22 + dr, 22 + dc, 1 if (max(abs(dr), abs(dc)) in (0, 2)) else 0)

    for i in range(8, size - 8):
        set_func(6, i, 1 if i % 2 == 0 else 0)
        set_func(i, 6, 1 if i % 2 == 0 else 0)

    set_func(size - 8, 8, 1)
    for i in range(9):
        if i != 6:
            is_func[8][i] = True
            is_func[i][8] = True
    for i in range(8):
        is_func[8][size - 1 - i] = True
        is_func[size - 1 - i][8] = True

    bit_stream = [(cw >> b) & 1 for cw in all_cw for b in range(7, -1, -1)]
    b_idx = 0
    col = size - 1
    upward = True
    while col > 0:
        if col == 6:
            col -= 1
        rows = range(size - 1, -1, -1) if upward else range(size)
        for r in rows:
            for dc in (0, -1):
                c = col + dc
                if not is_func[r][c]:
                    bit = bit_stream[b_idx] if b_idx < len(bit_stream) else 0
                    b_idx += 1
                    if (r + c) % 2 == 0:
                        bit ^= 1
                    mat[r][c] = bit
        col -= 2
        upward = not upward

    fmt = 0x77C4
    fmt_bits = [(fmt >> i) & 1 for i in range(14, -1, -1)]
    coords1 = [(8, 0), (8, 1), (8, 2), (8, 3), (8, 4), (8, 5), (8, 7), (8, 8),
               (7, 8), (5, 8), (4, 8), (3, 8), (2, 8), (1, 8), (0, 8)]
    coords2 = [(size - 1, 8), (size - 2, 8), (size - 3, 8), (size - 4, 8), (size - 5, 8), (size - 6, 8), (size - 7, 8),
               (8, size - 8), (8, size - 7), (8, size - 6), (8, size - 5), (8, size - 4), (8, size - 3), (8, size - 2), (8, size - 1)]
    for i, b in enumerate(fmt_bits):
        mat[coords1[i][0]][coords1[i][1]] = b
        mat[coords2[i][0]][coords2[i][1]] = b

    return [[bool(cell) for cell in row] for row in mat]


# ---------------------------------------------------------------------------
# Ultra-Smooth Liquid Glass 120Hz Multi-Game Windows Receiver UI
# ---------------------------------------------------------------------------


def apply_windows_liquid_glass(root: Any) -> None:
    if not IS_WINDOWS:
        return
    try:
        root.update_idletasks()
        hwnd = ctypes.windll.user32.GetParent(root.winfo_id())
        dwm = ctypes.windll.dwmapi
        dark = ctypes.c_int(1)
        dwm.DwmSetWindowAttribute(hwnd, 20, ctypes.byref(dark), ctypes.sizeof(dark))
        backdrop = ctypes.c_int(3)  # Acrylic Liquid Glass
        dwm.DwmSetWindowAttribute(hwnd, 38, ctypes.byref(backdrop), ctypes.sizeof(backdrop))
        corners = ctypes.c_int(2)
        dwm.DwmSetWindowAttribute(hwnd, 33, ctypes.byref(corners), ctypes.sizeof(corners))
    except Exception:
        pass


def _hex_to_rgb(h: str) -> tuple[int, int, int]:
    h = h.lstrip("#")
    return int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16)


def blend_hex(c1: str, c2: str, t: float) -> str:
    """Smoothly blends two hex colors for 120Hz glass & dock magnification animations."""
    t = max(0.0, min(1.0, t))
    r1, g1, b1 = _hex_to_rgb(c1)
    r2, g2, b2 = _hex_to_rgb(c2)
    r = int(r1 + (r2 - r1) * t)
    g = int(g1 + (g2 - g1) * t)
    b = int(b1 + (b2 - b1) * t)
    return f"#{r:02x}{g:02x}{b:02x}"


def draw_rounded_rect(canvas: Any, x1: float, y1: float, x2: float, y2: float, r: float, **kwargs: Any) -> int:
    r = min(r, max(1.0, (x2 - x1) * 0.5), max(1.0, (y2 - y1) * 0.5))
    pts = [
        x1 + r, y1, x2 - r, y1, x2, y1, x2, y1 + r,
        x2, y2 - r, x2, y2, x2 - r, y2, x1 + r, y2,
        x1, y2, x1, y2 - r, x1, y1 + r, x1, y1,
    ]
    return canvas.create_polygon(pts, smooth=True, **kwargs)


def launch_liquid_glass_gui(
    driver: MultiGameInputDriver,
    registry: DeviceRegistry,
    wifi: WifiEts2Server,
    usb: UsbTcpServer,
    bt: BluetoothEts2Server,
    pin: str,
    recent_logs: list[str],
) -> None:
    import tkinter as tk

    W, H = 860, 560
    root = tk.Tk()
    root.title("WinController • Liquid Glass 120Hz (ETS2 | FIFA 22 | GTA V)")
    root.geometry(f"{W}x{H}")
    root.resizable(False, False)
    root.configure(bg="#060a12")
    try:
        root.attributes("-alpha", 0.94)  # Deeper frosted glass translucency
    except Exception:
        pass
    apply_windows_liquid_glass(root)

    canvas = tk.Canvas(root, width=W, height=H, bg="#060a12", highlightthickness=0)
    canvas.pack(fill="both", expand=True)

    ok_u, usb_status = usb.start()
    ok_w, wifi_addr = wifi.start()
    ok_b, bt_status = bt.start()

    # Dedicated Game Switcher Dock + Control Dock Rows (bid, x1, y1, x2, y2, label, accent, row, icon)
    buttons = [
        # Row 1: Separate Game Switching Floating Dock (wave magnification + neighbor push-aside)
        ("game_ets2", 26, 84, 150, 122, "ETS2", "#f59e0b", "games", "wheel"),
        ("game_fifa22", 162, 84, 286, 122, "FIFA 22", "#10b981", "games", "ball"),
        ("game_gta5", 298, 84, 422, 122, "GTA V", "#d946ef", "games", "star"),
        # Row 2: USB Cable Bridge Floating Button
        ("usb", 458, 300, 812, 342, "Enable USB Cable Bridge (ADB)", "#7c3aed", "usb", "usb"),
        # Row 3: Wi-Fi QR & Copy IP Floating Dock Row
        ("qr", 458, 352, 628, 394, "Show Wi-Fi QR", "#06b6d4", "net", "qr"),
        ("copy", 642, 352, 812, 394, "Copy Wi-Fi IP", "#0284c7", "net", "copy"),
        # Row 4: Mode & Drive Keys Floating Dock Row
        ("driver", 458, 404, 628, 446, "Mode: Keyboard", "#d97706", "cfg", "pad"),
        ("keys", 642, 404, 812, 446, "Keys: WASD", "#0f766e", "cfg", "keys"),
    ]

    row_configs: dict[str, dict[str, float]] = {
        "games": {"gap": 12.0, "sigma": 118.0, "scale_x": 0.14, "scale_y": 0.24, "lift": 6.0},
        "usb": {"gap": 0.0, "sigma": 160.0, "scale_x": 0.035, "scale_y": 0.15, "lift": 4.5},
        "net": {"gap": 14.0, "sigma": 128.0, "scale_x": 0.09, "scale_y": 0.18, "lift": 5.0},
        "cfg": {"gap": 14.0, "sigma": 128.0, "scale_x": 0.09, "scale_y": 0.18, "lift": 5.0},
    }

    # Group buttons by row and compute each row's base horizontal center
    rows_map: dict[str, list[tuple[Any, ...]]] = {}
    for b in buttons:
        rows_map.setdefault(b[7], []).append(b)

    row_centers: dict[str, float] = {}
    for rname, rbtns in rows_map.items():
        row_centers[rname] = (rbtns[0][1] + rbtns[-1][3]) * 0.5

    # Per-button 120Hz Dock Hover Magnification + Spring Bounce state
    btn_anim: dict[str, dict[str, Any]] = {}
    for bid, x1, y1, x2, y2, _, _, _, _ in buttons:
        btn_anim[bid] = {
            "mag": 0.0,       # 0..1 smooth Gaussian wave magnification
            "hover": 0.0,     # 0..1 direct hover glow
            "press": 0.0,     # 0..1 tactile press depth
            "bounce_y": 0.0,  # spring bounce vertical offset
            "bounce_v": 0.0,  # spring bounce velocity
            "rect": (float(x1), float(y1), float(x2), float(y2)),
        }

    qr_url = f"http://{wifi_addr}/?pin={pin}" if pin else f"http://{wifi_addr}"
    state: dict[str, Any] = {
        "usb_status": usb_status if ok_u else f"Err: {usb_status}",
        "wifi_addr": wifi_addr if ok_w else "Offline",
        "bt_status": bt_status,
        "driver_label": "Keyboard ScanCode",
        "toast": "",
        "toast_until": 0.0,
        "s_steer": 0.0,
        "s_stick_y": 0.0,
        "s_gas": 0.0,
        "s_brake": 0.0,
        "phase": 0.0,
        "hover_btn": None,
        "pressed_btn": None,
        "show_qr": False,
        "qr_url": qr_url,
        "qr_matrix": make_qr_matrix(qr_url),
        "mouse_x": -999.0,
        "mouse_y": -999.0,
        "mouse_in": False,
    }

    def show_toast(msg: str) -> None:
        state["toast"] = msg
        state["toast_until"] = time.monotonic() + 2.8

    def trigger_bounce(bid: str, impulse: float = -4.8) -> None:
        if bid in btn_anim:
            btn_anim[bid]["bounce_v"] = impulse

    def run_adb_async() -> None:
        state["usb_status"] = "Bridging USB..."
        show_toast("Starting USB ADB Bridge...")

        def _worker() -> None:
            ok, msg = setup_adb_usb_bridge(usb.port, wifi.http_port)
            state["usb_status"] = msg
            show_toast(msg)

        threading.Thread(target=_worker, daemon=True).start()

    def hit_test_button(x: float, y: float) -> Optional[str]:
        # Check currently magnified/hovered button first so overlapping edges favor top button
        order = sorted(buttons, key=lambda b: btn_anim[b[0]]["mag"], reverse=True)
        for b in order:
            bid = b[0]
            rx1, ry1, rx2, ry2 = btn_anim[bid]["rect"]
            if rx1 <= x <= rx2 and ry1 <= y <= ry2:
                return bid
        return None

    def on_press(event: Any) -> None:
        state["mouse_x"] = float(event.x)
        state["mouse_y"] = float(event.y)
        state["mouse_in"] = True
        if state["show_qr"]:
            state["show_qr"] = False
            state["pressed_btn"] = None
            return
        hit = hit_test_button(float(event.x), float(event.y))
        state["pressed_btn"] = hit

    def on_release(event: Any) -> None:
        state["mouse_x"] = float(event.x)
        state["mouse_y"] = float(event.y)
        pressed = state["pressed_btn"]
        state["pressed_btn"] = None
        if not pressed:
            return
        hit = hit_test_button(float(event.x), float(event.y))
        if hit != pressed:
            return
        trigger_bounce(pressed, -5.2)
        if pressed == "game_ets2":
            driver.set_profile("ets2")
            show_toast("Switched to Euro Truck Simulator 2")
        elif pressed == "game_fifa22":
            driver.set_profile("fifa22")
            show_toast("Switched to FIFA 22 Gamepad")
        elif pressed == "game_gta5":
            driver.set_profile("gta5")
            show_toast("Switched to GTA V Controller")
        elif pressed == "usb":
            run_adb_async()
        elif pressed == "qr":
            state["show_qr"] = True
        elif pressed == "copy":
            ip = get_local_ip()
            root.clipboard_clear()
            root.clipboard_append(ip)
            root.update_idletasks()
            show_toast(f"Copied PC IP: {ip}")
        elif pressed == "driver":
            target = "xbox360" if driver.mode == "keyboard" else "keyboard"
            ok, msg = driver.set_mode(target)
            if ok:
                state["driver_label"] = msg
            show_toast(msg)
        elif pressed == "keys":
            nxt = "arrows" if driver.drive_scheme == "wasd" else "wasd"
            driver.set_drive_scheme(nxt)
            show_toast(f"Drive keys set to {driver.drive_scheme.upper()}")

    def on_motion(event: Any) -> None:
        state["mouse_x"] = float(event.x)
        state["mouse_y"] = float(event.y)
        state["mouse_in"] = True
        hovered = None if state["show_qr"] else hit_test_button(float(event.x), float(event.y))
        state["hover_btn"] = hovered
        canvas.config(cursor="hand2" if hovered else "")

    def on_leave(_event: Any) -> None:
        state["mouse_in"] = False
        state["hover_btn"] = None
        canvas.config(cursor="")

    canvas.bind("<ButtonPress-1>", on_press)
    canvas.bind("<ButtonRelease-1>", on_release)
    canvas.bind("<Motion>", on_motion)
    canvas.bind("<Leave>", on_leave)
    root.bind("<Escape>", lambda _e: state.__setitem__("show_qr", False))

    def draw_mini_icon(icon_kind: str, cx: float, cy: float, s: float, col: str) -> None:
        """Draws crisp scalable vector icons that zoom smoothly with the dock hover magnification."""
        r = 6.2 * s
        if icon_kind == "wheel":
            canvas.create_oval(cx - r, cy - r, cx + r, cy + r, outline=col, width=max(1.4, 1.8 * s))
            canvas.create_line(cx - r * 0.85, cy, cx + r * 0.85, cy, fill=col, width=max(1.2, 1.4 * s))
            canvas.create_line(cx, cy, cx, cy + r * 0.85, fill=col, width=max(1.2, 1.4 * s))
        elif icon_kind == "ball":
            canvas.create_oval(cx - r, cy - r, cx + r, cy + r, outline=col, width=max(1.4, 1.7 * s))
            canvas.create_oval(cx - r * 0.36, cy - r * 0.36, cx + r * 0.36, cy + r * 0.36, fill=col, outline="")
        elif icon_kind == "star":
            pts = []
            for i in range(10):
                ang = math.radians(i * 36 - 90)
                rad = r if i % 2 == 0 else r * 0.44
                pts.extend([cx + math.cos(ang) * rad, cy + math.sin(ang) * rad])
            canvas.create_polygon(pts, fill=col, outline="")
        elif icon_kind == "usb":
            canvas.create_line(cx - r, cy, cx + r, cy, fill=col, width=max(1.4, 1.7 * s))
            canvas.create_oval(cx - r - 1.5, cy - 2.0 * s, cx - r + 2.5 * s, cy + 2.0 * s, fill=col, outline="")
            canvas.create_line(cx - r * 0.2, cy, cx + r * 0.35, cy - r * 0.6, fill=col, width=max(1.2, 1.4 * s))
            canvas.create_line(cx - r * 0.2, cy, cx + r * 0.35, cy + r * 0.6, fill=col, width=max(1.2, 1.4 * s))
        elif icon_kind == "qr":
            d = r * 0.85
            canvas.create_rectangle(cx - d, cy - d, cx - d * 0.15, cy - d * 0.15, outline=col, width=max(1.2, 1.4 * s))
            canvas.create_rectangle(cx + d * 0.15, cy - d, cx + d, cy - d * 0.15, outline=col, width=max(1.2, 1.4 * s))
            canvas.create_rectangle(cx - d, cy + d * 0.15, cx - d * 0.15, cy + d, outline=col, width=max(1.2, 1.4 * s))
            canvas.create_rectangle(cx + d * 0.25, cy + d * 0.25, cx + d, cy + d, fill=col, outline="")
        elif icon_kind == "copy":
            d = r * 0.78
            canvas.create_rectangle(cx - d, cy - d * 0.5, cx + d * 0.35, cy + d, outline=col, width=max(1.2, 1.4 * s))
            canvas.create_rectangle(cx - d * 0.35, cy - d, cx + d, cy + d * 0.5, outline=col, width=max(1.2, 1.4 * s))
        elif icon_kind == "pad":
            canvas.create_oval(cx - r * 1.1, cy - r * 0.65, cx + r * 1.1, cy + r * 0.65, outline=col, width=max(1.3, 1.6 * s))
            canvas.create_line(cx - r * 0.55, cy, cx - r * 0.15, cy, fill=col, width=max(1.2, 1.4 * s))
            canvas.create_line(cx - r * 0.35, cy - r * 0.22, cx - r * 0.35, cy + r * 0.22, fill=col, width=max(1.2, 1.4 * s))
            canvas.create_oval(cx + r * 0.22, cy - r * 0.22, cx + r * 0.52, cy + r * 0.08, fill=col, outline="")
        elif icon_kind == "keys":
            d = r * 0.55
            canvas.create_rectangle(cx - d * 0.6, cy - d * 1.2, cx + d * 0.6, cy - d * 0.1, outline=col, width=max(1.1, 1.3 * s))
            canvas.create_rectangle(cx - d * 1.6, cy + d * 0.05, cx - d * 0.45, cy + d * 1.15, outline=col, width=max(1.1, 1.3 * s))
            canvas.create_rectangle(cx - d * 0.55, cy + d * 0.05, cx + d * 0.55, cy + d * 1.15, outline=col, width=max(1.1, 1.3 * s))
            canvas.create_rectangle(cx + d * 0.45, cy + d * 0.05, cx + d * 1.6, cy + d * 1.15, outline=col, width=max(1.1, 1.3 * s))

    def draw_dock_row(rname: str, *, base_bg: str, radius: float, base_font: int) -> None:
        """Draws a floating glass dock row with smooth hover magnification wave, neighbor push-aside & click bounce."""
        rbtns = rows_map[rname]
        cfg = row_configs[rname]
        gap = cfg["gap"]
        sx_max = cfg["scale_x"]
        sy_max = cfg["scale_y"]
        lift_max = cfg["lift"]

        # 1. Compute wave-magnified widths & heights, then lay out left-to-right pushing neighbors smoothly aside
        items: list[dict[str, Any]] = []
        total_w = 0.0
        for b in rbtns:
            bid, x1, y1, x2, y2, label, b_acc, _, icon_kind = b
            anim = btn_anim[bid]
            mag = anim["mag"]
            press = anim["press"]
            w0 = x2 - x1
            h0 = y2 - y1
            w = w0 * (1.0 + mag * sx_max - press * 0.03)
            h = h0 * (1.0 + mag * sy_max - press * 0.06)
            items.append({
                "bid": bid,
                "cy0": (y1 + y2) * 0.5,
                "w": w,
                "h": h,
                "label": label,
                "accent": b_acc,
                "icon": icon_kind,
                "mag": mag,
                "hover": anim["hover"],
                "press": press,
                "bounce_y": anim["bounce_y"],
            })
            total_w += w
        total_w += gap * max(0, len(items) - 1)

        cur_x = row_centers[rname] - total_w * 0.5
        for it in items:
            lift = it["mag"] * lift_max - it["press"] * 2.0 - it["bounce_y"]
            rx1 = cur_x
            rx2 = cur_x + it["w"]
            cy = it["cy0"] - lift
            ry1 = cy - it["h"] * 0.5
            ry2 = cy + it["h"] * 0.5
            it["rect"] = (rx1, ry1, rx2, ry2)
            btn_anim[it["bid"]]["rect"] = (rx1, ry1, rx2, ry2)
            cur_x = rx2 + gap

        # 2. Draw non-magnified buttons first and highest-magnified button on top for crisp floating depth
        for it in sorted(items, key=lambda x: x["mag"]):
            bid = it["bid"]
            rx1, ry1, rx2, ry2 = it["rect"]
            mag = it["mag"]
            hov = it["hover"]
            press = it["press"]
            b_acc = it["accent"]
            is_active = (rname == "games" and bid == f"game_{driver.profile}")

            label = it["label"]
            if bid == "driver":
                label = f"Mode: {state['driver_label'].split()[0]}"
            elif bid == "keys":
                label = f"Keys: {driver.drive_scheme.upper()}"

            # Translucent floating drop shadow underneath (deepens as button lifts)
            sh_off = 3.0 + mag * 6.5 - press * 2.0
            sh_pad = 1.5 + mag * 3.0
            draw_rounded_rect(
                canvas,
                rx1 - sh_pad,
                ry1 + sh_off,
                rx2 + sh_pad,
                ry2 + sh_off + 2.0,
                radius + 2.0,
                fill="#04070e",
                outline="",
            )

            # Soft outer glow halo on hover/active
            if mag > 0.06 or is_active:
                glow_t = max(mag * 0.55, 0.35 if is_active else 0.0)
                draw_rounded_rect(
                    canvas,
                    rx1 - 2.0,
                    ry1 - 2.0,
                    rx2 + 2.0,
                    ry2 + 2.0,
                    radius + 2.5,
                    fill="",
                    outline=blend_hex("#0b1222", b_acc, glow_t),
                    width=1.2 + mag * 1.4,
                )

            # Translucent floating glass surface fill
            if is_active:
                fill_c = blend_hex(b_acc, "#ffffff", mag * 0.14 + press * 0.08)
                outline_c = blend_hex(b_acc, "#f8fafc", 0.40 + mag * 0.45)
                txt_c = "#060a12"
            else:
                fill_c = blend_hex(base_bg, b_acc, mag * 0.48 + hov * 0.18 + press * 0.18)
                outline_c = blend_hex("#32476b", b_acc, 0.45 + mag * 0.55)
                if mag > 0.55 or press > 0.25:
                    outline_c = blend_hex(outline_c, "#f8fafc", 0.40)
                txt_c = "#ffffff" if (mag > 0.35 or is_active) else "#e2e8f0"

            draw_rounded_rect(
                canvas,
                rx1,
                ry1,
                rx2,
                ry2,
                radius + mag * 2.5,
                fill=fill_c,
                outline=outline_c,
                width=2.0 if (is_active or mag > 0.5) else 1.3,
            )

            # Top frosted-glass rim highlight
            rim_pad = max(10.0, radius)
            if rx2 - rx1 > rim_pad * 2 + 8:
                rim_col = blend_hex(fill_c, "#ffffff", 0.28 + mag * 0.42)
                canvas.create_line(rx1 + rim_pad, ry1 + 1.5, rx2 - rim_pad, ry1 + 1.5, fill=rim_col, width=1.4)

            # Magnified icon + crisp scaled text
            zoom_scale = 1.0 + mag * 0.24 - press * 0.05
            fsize = max(base_font, int(round(base_font * (1.0 + mag * 0.16))))
            cx_btn = (rx1 + rx2) * 0.5
            cy_btn = (ry1 + ry2) * 0.5
            # Position icon cleanly to the left of label
            est_text_w = len(label) * fsize * 0.62
            icon_gap = 10.0 * zoom_scale
            icon_x = max(rx1 + 14.0, cx_btn - est_text_w * 0.5 - icon_gap * 0.55)
            text_x = min(rx2 - 8.0, icon_x + icon_gap + est_text_w * 0.5)
            draw_mini_icon(it["icon"], icon_x, cy_btn, zoom_scale, txt_c)
            canvas.create_text(
                text_x,
                cy_btn,
                text=label,
                fill=txt_c,
                font=("Segoe UI", fsize, "bold"),
            )

    def render_frame() -> None:
        state["phase"] += 0.042
        theme = GAME_THEMES[driver.profile]
        accent = theme["accent"]

        # Ultra-smooth 120Hz exponential interpolation for telemetry
        alpha = 0.24
        state["s_steer"] += (driver.steer_val - state["s_steer"]) * alpha
        state["s_stick_y"] += (driver.stick_y - state["s_stick_y"]) * alpha
        state["s_gas"] += (driver.gas_val - state["s_gas"]) * alpha
        state["s_brake"] += (driver.brake_val - state["s_brake"]) * alpha

        # Ultra-smooth 120Hz Hover Magnification Wave + Spring Bounce physics
        mx, my = state["mouse_x"], state["mouse_y"]
        active_mouse = state["mouse_in"] and not state["show_qr"]
        for bid, x1, y1, x2, y2, _, _, rname, _ in buttons:
            anim = btn_anim[bid]
            cfg = row_configs[rname]
            cx0 = (x1 + x2) * 0.5
            cy0 = (y1 + y2) * 0.5

            if active_mouse:
                dy = abs(my - cy0)
                y_range = 44.0
                if dy < y_range:
                    vy = 1.0 - (dy / y_range)
                    vy = vy * vy * (3.0 - 2.0 * vy)  # smoothstep
                    dx = mx - cx0
                    hx = math.exp(-((dx / cfg["sigma"]) ** 2))
                    target_mag = vy * hx
                else:
                    target_mag = 0.0
            else:
                target_mag = 0.0

            is_h = state["hover_btn"] == bid
            is_p = state["pressed_btn"] == bid
            if is_h:
                target_mag = max(target_mag, 0.92)

            anim["mag"] += (target_mag - anim["mag"]) * 0.22
            anim["hover"] += ((1.0 if is_h else 0.0) - anim["hover"]) * 0.24
            anim["press"] += ((1.0 if is_p else 0.0) - anim["press"]) * 0.34

            # Damped harmonic spring bounce animation (pops up & settles smoothly)
            anim["bounce_v"] += -0.26 * anim["bounce_y"]
            anim["bounce_v"] *= 0.80
            anim["bounce_y"] += anim["bounce_v"]
            if abs(anim["bounce_y"]) < 0.02 and abs(anim["bounce_v"]) < 0.02:
                anim["bounce_y"] = 0.0
                anim["bounce_v"] = 0.0

        canvas.delete("all")

        # 1. Layered Liquid Glass Ambient Orbs (drifting smoothly at 120Hz)
        ox1 = 190 + math.sin(state["phase"] * 0.45) * 34
        oy1 = 180 + math.cos(state["phase"] * 0.35) * 24
        canvas.create_oval(ox1 - 210, oy1 - 210, ox1 + 210, oy1 + 210, fill=theme["orb1"], outline="")

        ox2 = 670 + math.cos(state["phase"] * 0.40) * 32
        oy2 = 360 + math.sin(state["phase"] * 0.30) * 22
        canvas.create_oval(ox2 - 220, oy2 - 220, ox2 + 220, oy2 + 220, fill=theme["orb2"], outline="")

        ox3 = 440 + math.sin(state["phase"] * 0.25) * 50
        oy3 = 90 + math.cos(state["phase"] * 0.25) * 16
        canvas.create_oval(ox3 - 150, oy3 - 110, ox3 + 150, oy3 + 110, fill="#0e1a36", outline="")

        # 2. Top Liquid Glass Header with Specular Sweep
        draw_rounded_rect(canvas, 22, 16, W - 22, 70, 20, fill="#10192b", outline="#32476b", width=1.6)
        sheen_x = 60 + ((math.sin(state["phase"] * 0.5) + 1) * 0.5) * (W - 260)
        canvas.create_line(sheen_x, 17, sheen_x + 140, 17, fill="#93c5fd", width=1.5)
        canvas.create_text(44, 43, text="WINCONTROLLER", fill="#f8fafc", font=("Segoe UI", 14, "bold"), anchor="w")
        canvas.create_text(218, 43, text=f"•  {theme['title']}", fill=accent, font=("Segoe UI", 10, "bold"), anchor="w")

        # Multi-Device Live Pill
        active_devs = registry.list_active()
        dev_count = len(active_devs)
        is_live = dev_count > 0 or (time.monotonic() - driver.last_packet_ts) < 3.0
        pill_col = "#22c55e" if is_live else "#64748b"
        pill_bg = "#0c2920" if is_live else "#141f33"
        pill_txt = f"● {max(dev_count, 1) if is_live else 0} DEVICES LIVE" if is_live else "● 0 DEVICES"
        draw_rounded_rect(canvas, W - 280, 27, W - 110, 59, 15, fill=pill_bg, outline=pill_col, width=1.5)
        canvas.create_text(W - 195, 43, text=pill_txt, fill=pill_col, font=("Segoe UI", 9, "bold"))

        draw_rounded_rect(canvas, W - 98, 27, W - 36, 59, 15, fill="#172554", outline="#38bdf8", width=1.2)
        canvas.create_text(W - 67, 43, text="120Hz", fill="#38bdf8", font=("Segoe UI", 9, "bold"))

        # Connected Devices Bar (Top Right beside Game Dock)
        draw_rounded_rect(canvas, 440, 84, W - 22, 122, 14, fill="#0e1729", outline="#283a5a", width=1.2)
        if active_devs:
            tags = "  |  ".join(f"{d['source']}" for d in active_devs[:4])
            canvas.create_text(458, 103, text=f"Connected ({dev_count}): {tags}", fill="#38bdf8", font=("Segoe UI", 9, "bold"), anchor="w")
        else:
            canvas.create_text(458, 103, text="Multi-Device Ready: Connect USB + Wi-Fi + Bluetooth together", fill="#94a3b8", font=("Segoe UI", 8, "bold"), anchor="w")

        # 3. Left Frosted Glass Telemetry Card
        card_bg = "#0c0a0f" if driver.profile == "fifa22" else "#0f182a"
        card_out = "#7f1d1d" if driver.profile == "fifa22" else "#2c4166"
        draw_rounded_rect(canvas, 22, 136, 428, 466, 22, fill=card_bg, outline=card_out, width=1.6)
        canvas.create_line(46, 137, 404, 137, fill="#ef4444" if driver.profile == "fifa22" else "#6084ba", width=1.2)

        if driver.profile == "fifa22":
            # Dedicated FIFA 22 FC Mobile Live Receiver UI (Black & Red Glass + Pitch Lines + Action Arc)
            canvas.create_text(44, 160, text="FIFA 22  •  FC MOBILE LIVE PAD", fill="#fca5a5", font=("Segoe UI", 9, "bold"), anchor="w")
            # Subtle stadium pitch center line & circle backdrop
            canvas.create_line(225, 178, 225, 400, fill="#1f1419", width=1.5)
            canvas.create_oval(188, 252, 262, 326, outline="#1f1419", width=1.5)

            # Left: 360° FC Mobile Virtual Analog Stick
            wx, wy, wr = 118, 286, 66
            canvas.create_oval(wx - wr - 3, wy - wr - 3, wx + wr + 3, wy + wr + 3, outline="#ef4444", width=1.8)
            canvas.create_oval(wx - wr, wy - wr, wx + wr, wy + wr, fill="#110b0e", outline="#3f1720", width=6)
            # 4-way ticks
            canvas.create_line(wx, wy - wr + 8, wx, wy - wr + 18, fill="#7f1d1d", width=2)
            canvas.create_line(wx, wy + wr - 8, wx, wy + wr - 18, fill="#7f1d1d", width=2)
            canvas.create_line(wx - wr + 8, wy, wx - wr + 18, wy, fill="#7f1d1d", width=2)
            canvas.create_line(wx + wr - 8, wy, wx + wr - 18, wy, fill="#7f1d1d", width=2)
            kx = wx + state["s_steer"] * (wr - 22)
            ky = wy + state["s_stick_y"] * (wr - 22)
            canvas.create_line(wx, wy, kx, ky, fill="#ef4444", width=3, capstyle="round")
            canvas.create_oval(kx - 20, ky - 20, kx + 20, ky + 20, fill="#dc2626", outline="#fecaca", width=2)
            canvas.create_text(kx, ky, text="360°", fill="#ffffff", font=("Segoe UI", 7, "bold"))
            canvas.create_text(wx, 376, text="FC MOBILE STICK", fill="#94a3b8", font=("Segoe UI", 8, "bold"))

            # Top Modifier Pills (L2 JOCKEY | L1 CHIP | R1 FINESSE)
            held = driver.active_buttons
            for mx_p, bkey, mlbl in [(248, "jockey", "L2 JOCKEY"), (312, "chip", "L1 CHIP"), (378, "finesse", "R1 FINESSE")]:
                on = bkey in held
                draw_rounded_rect(
                    canvas, mx_p - 29, 182, mx_p + 29, 206, 10,
                    fill="#dc2626" if on else "#170d12",
                    outline="#fecaca" if on else "#7f1d1d",
                    width=1.8 if on else 1.1,
                )
                canvas.create_text(mx_p, 194, text=mlbl, fill="#ffffff" if on else "#cbd5e1", font=("Segoe UI", 7, "bold"))

            # Right: Iconic FC Mobile Circular Action Arc (THROUGH, SHOOT, LOB, PASS, SPRINT)
            fc_arc = [
                (266, 250, 24, "through", "THRU", "#f59e0b"),
                (342, 246, 27, "shoot", "SHOOT", "#ef4444"),
                (244, 326, 22, "lob", "LOB", "#3b82f6"),
                (304, 332, 26, "pass", "PASS", "#22c55e"),
                (372, 322, 30, "sprint", "SPRINT", "#dc2626"),
            ]
            for fx, fy, fr, bkey, flbl, fcol in fc_arc:
                on = bkey in held
                rad = fr + (4.0 if on else 0.0)
                if on:
                    canvas.create_oval(fx - rad - 4, fy - rad - 4, fx + rad + 4, fy + rad + 4, fill="", outline="#fecaca", width=2.0)
                fill_c = fcol if on else "#160c10"
                out_c = "#ffffff" if on else fcol
                canvas.create_oval(fx - rad, fy - rad, fx + rad, fy + rad, fill=fill_c, outline=out_c, width=2.2 if on else 1.6)
                canvas.create_text(fx, fy, text=flbl, fill="#ffffff", font=("Segoe UI", 8 if on else 7, "bold"))

            canvas.create_text(312, 376, text="FC MOBILE ACTION ARC", fill="#94a3b8", font=("Segoe UI", 8, "bold"))
        else:
            canvas.create_text(44, 160, text=f"LIVE TELEMETRY  ({driver.profile.upper()})", fill="#94a3b8", font=("Segoe UI", 9, "bold"), anchor="w")
            # Smooth Rotating Wheel / Analog Stick Visual (ETS2 & GTA V)
            wx, wy, wr = 156, 286, 80
            canvas.create_oval(wx - wr - 4, wy - wr - 4, wx + wr + 4, wy + wr + 4, outline=accent, width=2)
            canvas.create_oval(wx - wr, wy - wr, wx + wr, wy + wr, outline="#1e293b", width=16)
            if driver.profile == "ets2":
                ang = math.radians(state["s_steer"] * 200.0 - 90.0)
                mx_w, my_w = wx + math.cos(ang) * wr, wy + math.sin(ang) * wr
                canvas.create_oval(mx_w - 7, my_w - 7, mx_w + 7, my_w + 7, fill="#ef4444", outline="#fecaca", width=1.5)
                for off in (0, 120, 240):
                    sr = math.radians(state["s_steer"] * 200.0 + off + 90.0)
                    canvas.create_line(wx, wy, wx + math.cos(sr) * (wr - 10), wy + math.sin(sr) * (wr - 10), fill="#475569", width=7, capstyle="round")
                canvas.create_oval(wx - 24, wy - 24, wx + 24, wy + 24, fill="#0b1220", outline=accent, width=2)
                canvas.create_text(wx, wy, text=f"{int(state['s_steer'] * 100)}%", fill="#f8fafc", font=("Segoe UI", 9, "bold"))
                canvas.create_text(wx, 392, text="STEERING WHEEL", fill="#94a3b8", font=("Segoe UI", 8, "bold"))
            else:
                kx = wx + state["s_steer"] * (wr - 26)
                ky = wy + state["s_stick_y"] * (wr - 26)
                canvas.create_line(wx, wy, kx, ky, fill=accent, width=3)
                canvas.create_oval(kx - 22, ky - 22, kx + 22, ky + 22, fill=accent, outline="#f8fafc", width=2)
                canvas.create_text(wx, 392, text="ANALOG STICK", fill="#94a3b8", font=("Segoe UI", 8, "bold"))

            # Smooth Analog Brake & Gas Bars
            for bx_bar, val, col, lbl in [
                (292, state["s_brake"], "#ef4444", "BRAKE"),
                (360, state["s_gas"], "#22c55e", "GAS"),
            ]:
                top_y, bot_y = 200, 372
                draw_rounded_rect(canvas, bx_bar - 20, top_y, bx_bar + 20, bot_y, 12, fill="#080e1a", outline="#283a5a", width=1.2)
                fill_h = (bot_y - top_y - 6) * max(0.0, min(1.0, val))
                if fill_h > 3:
                    draw_rounded_rect(canvas, bx_bar - 15, bot_y - 3 - fill_h, bx_bar + 15, bot_y - 3, 9, fill=col, outline="")
                canvas.create_text(bx_bar, 392, text=lbl, fill="#cbd5e1", font=("Segoe UI", 8, "bold"))
                canvas.create_text(bx_bar, 186, text=f"{int(val * 100)}%", fill=col, font=("Segoe UI", 8, "bold"))

        draw_rounded_rect(canvas, 40, 412, 410, 448, 12, fill="#0a1222", outline="#1e2d47", width=1)
        canvas.create_text(225, 430, text=driver.last_action, fill="#e2e8f0", font=("Segoe UI", 9, "bold"))

        # 4. Right Frosted Glass Controls Card
        draw_rounded_rect(canvas, 440, 136, W - 22, 466, 22, fill="#0f182a", outline="#2c4166", width=1.6)
        canvas.create_line(464, 137, W - 46, 137, fill="#6084ba", width=1.2)
        canvas.create_text(460, 160, text="CONNECTIONS & CONTROLS", fill="#94a3b8", font=("Segoe UI", 9, "bold"), anchor="w")

        rows = [
            ("USB", state["usb_status"], "#c084fc"),
            ("Wi-Fi", f"http://{state['wifi_addr']}  (UDP 8766)", "#4ade80"),
            ("Bluetooth", state["bt_status"], "#38bdf8"),
            ("PC PIN", pin if pin else "Disabled", "#facc15"),
        ]
        ry = 192
        for k, v, col in rows:
            canvas.create_text(460, ry, text=k, fill="#94a3b8", font=("Segoe UI", 9, "bold"), anchor="w")
            canvas.create_text(544, ry, text=v, fill=col, font=("Consolas", 9, "bold"), anchor="w")
            ry += 24

        # 5. Floating Glass Dock Rows (Hover Magnification Wave + Neighbor Push-Aside + Bounce)
        draw_dock_row("games", base_bg="#10192b", radius=14.0, base_font=10)
        draw_dock_row("usb", base_bg="#16233a", radius=13.0, base_font=9)
        draw_dock_row("net", base_bg="#16233a", radius=13.0, base_font=9)
        draw_dock_row("cfg", base_bg="#16233a", radius=13.0, base_font=9)

        # 6. Bottom Glass Ticker
        draw_rounded_rect(canvas, 22, 482, W - 22, H - 18, 16, fill="#0e1729", outline="#283a5a", width=1.2)
        if state["toast"] and time.monotonic() < state["toast_until"]:
            canvas.create_text(44, 512, text=f"✦ {state['toast']}", fill=accent, font=("Segoe UI", 9, "bold"), anchor="w")
        else:
            last_line = recent_logs[-1] if recent_logs else "Ready — Switch ETS2 / FIFA 22 / GTA V above or scan Wi-Fi QR."
            canvas.create_text(44, 512, text=last_line, fill="#94a3b8", font=("Consolas", 9), anchor="w")

        # 7. Liquid Glass Wi-Fi QR Modal
        if state["show_qr"]:
            canvas.create_rectangle(0, 0, W, H, fill="#050811", stipple="gray75", outline="")
            cx1, cy1, cx2, cy2 = 258, 72, W - 258, H - 64
            draw_rounded_rect(canvas, cx1, cy1, cx2, cy2, 24, fill="#111a2e", outline="#38bdf8", width=2)
            canvas.create_text(W / 2, cy1 + 30, text="SINGLE QR FOR ALL DEVICES (P1–P4)", fill="#38bdf8", font=("Segoe UI", 11, "bold"))
            mat = state["qr_matrix"]
            n, cell = len(mat), 7
            q_size = n * cell
            qx, qy = (W - q_size) / 2, cy1 + 54
            draw_rounded_rect(canvas, qx - 16, qy - 16, qx + q_size + 16, qy + q_size + 16, 16, fill="#ffffff", outline="")
            for r in range(n):
                row = mat[r]
                for c in range(n):
                    if row[c]:
                        canvas.create_rectangle(qx + c * cell, qy + r * cell, qx + (c + 1) * cell, qy + (r + 1) * cell, fill="#090d14", outline="")
            canvas.create_text(W / 2, qy + q_size + 36, text=state["qr_url"], fill="#e2e8f0", font=("Consolas", 9, "bold"))
            canvas.create_text(W / 2, cy2 - 22, text="Click anywhere or press ESC to close", fill="#94a3b8", font=("Segoe UI", 8))

        root.after(8, render_frame)  # 120Hz smooth tick

    render_frame()

    def on_close() -> None:
        driver.release_all()
        usb.stop()
        wifi.stop()
        bt.stop()
        root.destroy()

    root.protocol("WM_DELETE_WINDOW", on_close)
    root.mainloop()


def main() -> None:
    parser = argparse.ArgumentParser(description="WinController - Multi-Game Liquid Glass 120Hz Receiver")
    parser.add_argument("--port", type=int, default=8765, help="Wi-Fi HTTP port")
    parser.add_argument("--udp-port", type=int, default=8766, help="Wi-Fi UDP port")
    parser.add_argument("--usb-port", type=int, default=8767, help="USB TCP port")
    parser.add_argument("--bt-channel", type=int, default=4, help="Bluetooth RFCOMM channel")
    parser.add_argument("--pin", type=str, default=None, help="4-digit PIN ('' to disable)")
    parser.add_argument("--headless", action="store_true", help="Run without GUI")
    args = parser.parse_args()

    pin = f"{random.randint(1000, 9999)}" if args.pin is None else args.pin
    recent_logs: list[str] = []

    def log(msg: str) -> None:
        line = f"[{datetime.now().strftime('%H:%M:%S')}] {msg}"
        recent_logs.append(line)
        if len(recent_logs) > 20:
            recent_logs.pop(0)
        print(line, flush=True)

    registry = DeviceRegistry()
    driver = MultiGameInputDriver(logger=log)
    dispatcher = MultiGameDispatcher(driver=driver, registry=registry, pin=pin, logger=log)
    wifi = WifiEts2Server(dispatcher=dispatcher, http_port=args.port, udp_port=args.udp_port, logger=log)
    usb = UsbTcpServer(dispatcher=dispatcher, port=args.usb_port, logger=log)
    bt = BluetoothEts2Server(dispatcher=dispatcher, channel=args.bt_channel, logger=log)

    if args.headless:
        usb.start()
        wifi.start()
        bt.start()
        print(f"PIN: {pin if pin else 'Disabled'} | Press Ctrl+C to stop.")
        try:
            while True:
                time.sleep(1)
        except KeyboardInterrupt:
            driver.release_all()
            usb.stop()
            wifi.stop()
            bt.stop()
        return

    try:
        launch_liquid_glass_gui(driver, registry, wifi, usb, bt, pin, recent_logs)
    except Exception as exc:
        log(f"GUI unavailable ({exc}); running headless.")
        usb.start()
        wifi.start()
        bt.start()
        try:
            while True:
                time.sleep(1)
        except KeyboardInterrupt:
            driver.release_all()
            usb.stop()
            wifi.stop()
            bt.stop()


if __name__ == "__main__":
    main()
