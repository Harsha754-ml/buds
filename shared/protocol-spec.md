# Buds Protocol & Compatibility Specification

## Design Rules

1. **Read-only by default**: Device discovery and probing never write configuration, modify firmware, or issue destructive commands.
2. **Protocol gating**: Manufacturer-specific frames (such as RCSP `FE DC BA ... EF`) are **never** sent to arbitrary generic SPP (`00001101`) devices. RCSP probing is permitted only when:
   - the device advertises the RCSP UUID (`0000fd2d-0000-1000-8000-00805f9b34fb`), **or**
   - the device matches an explicit entry in `compatibility-registry.json` with `rcspSupported: true`, **or**
   - the user explicitly triggers an experimental diagnostic probe inside Protocol Lab.
3. **Null vs Zero**: Unavailable battery levels are strictly `null`. `0%` means the device genuinely reported zero percent.
4. **Honest capability reporting**: Split Left / Right / Case levels are displayed only when actually returned by a verified transport. Single aggregate values are never fabricated into per-bud values.

## RCSP Frame Format

```
Offset  Size   Description
0       3      Preamble: FE DC BA
3       1      Flags (bit 7 = command/request, bit 6 = expects response; 0xC0 = request+ack, 0x00 = response)
4       1      Opcode (0x02 = get device info, 0x0E = sys notify, 0xF4 = vendor notify)
5       2      Body length (big-endian unsigned 16-bit, max 512)
7       N      Body bytes
7+N     1      Terminator: EF
```

## Device Information Request & Battery Triple

- Request: `Flags=0xC0`, `Opcode=0x02`, `Body=[seq, FF, FF, FF, FF]` (`seq` in `1..255`, never `0`).
- Response: `Flags=0x00`, `Opcode=0x02`, `Body=[status, seq, ...TLV attributes]`.
  - `status == 0x00`: success. Non-zero means rejected.
  - Attribute TLV: `[length, type, value...(length - 1 bytes)]`.
  - Attribute `0x07` (battery triple): `[left, right, case]`.
  - Each battery byte: bit 7 = charging flag, bits 0..6 = percentage (`0..100`). Value `255` or `(raw & 0x7F) > 100` means unavailable (`null`).

## Notification ACK

When an unsolicited command arrives with `Opcode` in `{0x0E, 0xF4}`, `(Flags & 0x80) != 0`, and `Body.Length >= 1`, reply with `Flags=0x00`, `Opcode=incoming.Opcode`, `Body=[0x00, incoming.Body[0]]`.

## Standard BLE Battery Service

- Service UUID: `0000180f-0000-1000-8000-00805f9b34fb`
- Characteristic UUID: `00002a19-0000-1000-8000-00805f9b34fb`
- Multiple instances are read and reported individually as `BatteryService #1`, `#2`, etc. Buds never guesses which instance maps to Left, Right, or Case without verified descriptor metadata.

## Test Fixtures

`shared/test-fixtures/rcsp-vectors.json` contains shared byte vectors validated identically by both `Buds.Core.Tests` (C# / xUnit) and `Buds.Android` (Kotlin / JUnit).
