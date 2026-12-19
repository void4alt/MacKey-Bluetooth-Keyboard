import AppKit
import ApplicationServices
import CoreGraphics
import Foundation
import Network

// 4-byte binary packet: [op, modifier, keycodeOrLo, hi]
private enum OpCode: UInt8 {
    case keyDown = 0x01
    case keyUp = 0x02
    case modifierUpdate = 0x03
    case releaseAll = 0x04
    case consumerKey = 0x05
    case ping = 0x06
}

// USB HID Usage Page 0x07 -> macOS CGKeyCode (ANSI)
private let hidToMacKeyCode: [UInt8: CGKeyCode] = [
    0x04: 0x00, // A
    0x05: 0x0B, // B
    0x06: 0x08, // C
    0x07: 0x02, // D
    0x08: 0x0E, // E
    0x09: 0x03, // F
    0x0A: 0x05, // G
    0x0B: 0x04, // H
    0x0C: 0x22, // I
    0x0D: 0x26, // J
    0x0E: 0x28, // K
    0x0F: 0x25, // L
    0x10: 0x2E, // M
    0x11: 0x2D, // N
    0x12: 0x1F, // O
    0x13: 0x23, // P
    0x14: 0x0C, // Q
    0x15: 0x0F, // R
    0x16: 0x01, // S
    0x17: 0x11, // T
    0x18: 0x20, // U
    0x19: 0x09, // V
    0x1A: 0x0D, // W
    0x1B: 0x07, // X
    0x1C: 0x10, // Y
    0x1D: 0x06, // Z

    0x1E: 0x12, // 1
    0x1F: 0x13, // 2
    0x20: 0x14, // 3
    0x21: 0x15, // 4
    0x22: 0x17, // 5
    0x23: 0x16, // 6
    0x24: 0x1A, // 7
    0x25: 0x1C, // 8
    0x26: 0x19, // 9
    0x27: 0x1D, // 0

    0x28: 0x24, // Return
    0x29: 0x35, // Escape
    0x2A: 0x33, // Backspace (Delete)
    0x2B: 0x30, // Tab
    0x2C: 0x31, // Space
    0x2D: 0x1B, // -
    0x2E: 0x18, // =
    0x2F: 0x21, // [
    0x30: 0x1E, // ]
    0x31: 0x2A, // \
    0x33: 0x29, // ;
    0x34: 0x27, // '
    0x35: 0x32, // `
    0x36: 0x2B, // ,
    0x37: 0x2F, // .
    0x38: 0x2C, // /
    0x39: 0x39, // Caps Lock

    0x3A: 0x7A, // F1
    0x3B: 0x78, // F2
    0x3C: 0x63, // F3
    0x3D: 0x76, // F4
    0x3E: 0x60, // F5
    0x3F: 0x61, // F6
    0x40: 0x62, // F7
    0x41: 0x64, // F8
    0x42: 0x65, // F9
    0x43: 0x6D, // F10
    0x44: 0x67, // F11
    0x45: 0x6F, // F12

    0x4A: 0x73, // Home
    0x4B: 0x74, // PageUp
    0x4C: 0x75, // Forward Delete
    0x4D: 0x77, // End
    0x4E: 0x79, // PageDown
    0x4F: 0x7C, // Right Arrow
    0x50: 0x7B, // Left Arrow
    0x51: 0x7D, // Down Arrow
    0x52: 0x7E  // Up Arrow
]

private var heldKeys = Set<CGKeyCode>()
private let eventQueue = DispatchQueue(label: "mackey.event.queue", qos: .userInteractive)
private let eventSource = CGEventSource(stateID: .hidSystemState)
private var hasLoggedFirstPacket = false

private func cgFlags(from modifierMask: UInt8) -> CGEventFlags {
    var flags: CGEventFlags = []
    if (modifierMask & 0x11) != 0 { flags.insert(.maskControl) }
    if (modifierMask & 0x22) != 0 { flags.insert(.maskShift) }
    if (modifierMask & 0x44) != 0 { flags.insert(.maskAlternate) }
    if (modifierMask & 0x88) != 0 { flags.insert(.maskCommand) }
    return flags
}

private func postKey(hidCode: UInt8, modifierMask: UInt8, isDown: Bool) {
    if hidCode == 0x39 && isDown {
        // Toggle Caps Lock via HID-style key up/down
        if let downEv = CGEvent(keyboardEventSource: eventSource, virtualKey: 0x39, keyDown: true),
           let upEv = CGEvent(keyboardEventSource: eventSource, virtualKey: 0x39, keyDown: false) {
            downEv.post(tap: .cghidEventTap)
            upEv.post(tap: .cghidEventTap)
        }
        return
    }

    guard let macKey = hidToMacKeyCode[hidCode] else { return }
    if isDown {
        heldKeys.insert(macKey)
    } else {
        heldKeys.remove(macKey)
    }

    guard let event = CGEvent(keyboardEventSource: eventSource, virtualKey: macKey, keyDown: isDown) else { return }
    event.flags = cgFlags(from: modifierMask)
    event.post(tap: .cghidEventTap)
}

private func releaseAll() {
    for macKey in heldKeys {
        if let event = CGEvent(keyboardEventSource: eventSource, virtualKey: macKey, keyDown: false) {
            event.flags = []
            event.post(tap: .cghidEventTap)
        }
    }
    heldKeys.removeAll()
}

private func postConsumerKey(mask: UInt16) {
    // Matches HidConstants.CONSUMER_* bitmasks
    let nxKey: Int32?
    switch mask {
    case 0x0001: nxKey = 16 // NX_KEYTYPE_PLAY
    case 0x0002: nxKey = 17 // NX_KEYTYPE_NEXT
    case 0x0004: nxKey = 18 // NX_KEYTYPE_PREVIOUS
    case 0x0010: nxKey = 0  // NX_KEYTYPE_SOUND_UP
    case 0x0020: nxKey = 1  // NX_KEYTYPE_SOUND_DOWN
    case 0x0040: nxKey = 7  // NX_KEYTYPE_MUTE
    case 0x0080: nxKey = 2  // NX_KEYTYPE_BRIGHTNESS_UP
    case 0x0100: nxKey = 3  // NX_KEYTYPE_BRIGHTNESS_DOWN
    default: nxKey = nil
    }
    guard let key = nxKey else { return }
    for isDown in [true, false] {
        let flags = NSEvent.ModifierFlags(rawValue: isDown ? 0x0A00 : 0x0B00)
        let data1 = Int((key << 16) | (isDown ? 0x0A00 : 0x0B00))
        if let ev = NSEvent.otherEvent(
            with: .systemDefined,
            location: .zero,
            modifierFlags: flags,
            timestamp: 0,
            windowNumber: 0,
            context: nil,
            subtype: 8,
            data1: data1,
            data2: -1
        )?.cgEvent {
            ev.post(tap: .cghidEventTap)
        }
    }
}

private func handlePacket(_ bytes: [UInt8]) {
    guard bytes.count == 4, let op = OpCode(rawValue: bytes[0]) else { return }
    let modifier = bytes[1]
    let keyOrLo = bytes[2]
    let hi = bytes[3]

    eventQueue.async {
        if !hasLoggedFirstPacket {
            hasLoggedFirstPacket = true
            print("First keystroke packet received!")
            if !AXIsProcessTrusted() {
                print("WARNING: Accessibility permission missing — macOS is ignoring keystrokes!")
            }
        }
        switch op {
        case .keyDown:
            postKey(hidCode: keyOrLo, modifierMask: modifier, isDown: true)
        case .keyUp:
            postKey(hidCode: keyOrLo, modifierMask: modifier, isDown: false)
        case .modifierUpdate:
            break
        case .releaseAll:
            releaseAll()
        case .consumerKey:
            let mask = UInt16(keyOrLo) | (UInt16(hi) << 8)
            postConsumerKey(mask: mask)
        case .ping:
            break
        }
    }
}

private func readLoop(connection: NWConnection, buffer: Data = Data()) {
    connection.receive(minimumIncompleteLength: 4, maximumLength: 4096) { data, _, isComplete, error in
        var combined = buffer
        if let data = data, !data.isEmpty {
            combined.append(data)
            while combined.count >= 4 {
                let packet = Array(combined.prefix(4))
                combined.removeFirst(4)
                handlePacket(packet)
            }
        }
        if isComplete || error != nil {
            eventQueue.async { releaseAll() }
            print("Disconnected.")
            connection.cancel()
            return
        }
        readLoop(connection: connection, buffer: combined)
    }
}

private func localIPv4Addresses() -> [String] {
    var result: [String] = []
    var ifaddr: UnsafeMutablePointer<ifaddrs>?
    guard getifaddrs(&ifaddr) == 0, let first = ifaddr else { return result }
    defer { freeifaddrs(ifaddr) }

    var ptr: UnsafeMutablePointer<ifaddrs>? = first
    while let current = ptr {
        let addr = current.pointee.ifa_addr.pointee
        if addr.sa_family == UInt8(AF_INET) {
            let name = String(cString: current.pointee.ifa_name)
            if name != "lo0" {
                var hostname = [CChar](repeating: 0, count: Int(NI_MAXHOST))
                getnameinfo(
                    current.pointee.ifa_addr,
                    socklen_t(addr.sa_len),
                    &hostname,
                    socklen_t(hostname.count),
                    nil,
                    0,
                    NI_NUMERICHOST
                )
                let ip = String(cString: hostname)
                if !ip.hasPrefix("169.254.") {
                    result.append("\(name): \(ip)")
                }
            }
        }
        ptr = current.pointee.ifa_next
    }
    return result
}

// Check macOS Accessibility permission
let options = [kAXTrustedCheckOptionPrompt.takeUnretainedValue() as String: true] as CFDictionary
let trusted = AXIsProcessTrustedWithOptions(options)
if !trusted {
    print("WARNING: Grant Accessibility permission to Terminal in System Settings > Privacy & Security > Accessibility.")
}

let tcpOptions = NWProtocolTCP.Options()
tcpOptions.noDelay = true
let params = NWParameters(tls: nil, tcp: tcpOptions)
params.allowLocalEndpointReuse = true

let port: NWEndpoint.Port = 8765
let listener = try NWListener(using: params, on: port)
let hostName = Host.current().localizedName ?? "MacBook"
listener.service = NWListener.Service(name: hostName, type: "_mackey._tcp")

listener.stateUpdateHandler = { state in
    switch state {
    case .ready:
        print("MacKey Wi-Fi Receiver ready on port \(port) (Bonjour: _mackey._tcp)")
        let ips = localIPv4Addresses()
        if ips.isEmpty {
            print("Connect your Mac to your phone's Hotspot or Wi-Fi.")
        } else {
            print("Local IP(s): \(ips.joined(separator: " | "))")
        }
        print("Waiting for MacKey app...")
    case .failed(let err):
        print("Listener failed: \(err)")
        exit(1)
    default:
        break
    }
}

listener.newConnectionHandler = { connection in
    print("Phone connected: \(connection.endpoint)")
    connection.stateUpdateHandler = { st in
        if case .failed(let err) = st {
            print("Connection error: \(err)")
        }
    }
    connection.start(queue: .global(qos: .userInteractive))
    readLoop(connection: connection)
}

listener.start(queue: .main)
dispatchMain()
