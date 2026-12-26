namespace Buds.Core;

/// <summary>Shared read-only RCSP protocol helpers and well-known Bluetooth UUIDs.</summary>
public static class RcspProtocol
{
    public const byte FlagRequestWithResponse = 0xc0;
    public const byte FlagResponse = 0x00;
    public const byte FlagCommandBit = 0x80;

    public const byte OpcodeGetDeviceInfo = 0x02;
    public const byte OpcodeSysInfoNotify = 0x0e;
    public const byte OpcodeVendorNotify = 0xf4;

    public const byte AttributeBatteryTriple = 0x07;

    /// <summary>Bluetooth Classic RFCOMM UUIDs probed in priority order for split-battery telemetry.</summary>
    public static readonly Guid[] CandidateRfcommUuids =
    [
        new("0000fd2d-0000-1000-8000-00805f9b34fb"), // Xiaomi / Redmi / POCO RCSP
        new("00001101-0000-1000-8000-00805f9b34fb"), // Standard Bluetooth SPP
    ];

    /// <summary>Standard Bluetooth SIG BLE Battery Service UUID (0x180F).</summary>
    public static readonly Guid BleBatteryServiceUuid = new("0000180f-0000-1000-8000-00805f9b34fb");

    /// <summary>Standard Bluetooth SIG BLE Battery Level Characteristic UUID (0x2A19).</summary>
    public static readonly Guid BleBatteryLevelCharacteristicUuid = new("00002a19-0000-1000-8000-00805f9b34fb");

    /// <summary>Google Fast Pair service UUID (0xFE2C).</summary>
    public static readonly Guid FastPairServiceUuid = new("0000fe2c-0000-1000-8000-00805f9b34fb");

    /// <summary>Builds a read-only device information query frame requesting battery fields.</summary>
    public static Frame CreateDeviceInfoRequest(byte sequenceNumber = 1) =>
        new(FlagRequestWithResponse, OpcodeGetDeviceInfo, [sequenceNumber, 0xff, 0xff, 0xff, 0xff]);

    /// <summary>Builds a generic ACK frame for unsolicited notification opcodes.</summary>
    public static bool TryCreateNotificationAck(Frame incoming, out Frame? ack)
    {
        ack = null;
        if (incoming.Opcode is OpcodeSysInfoNotify or OpcodeVendorNotify
            && (incoming.Flags & FlagCommandBit) != 0
            && incoming.Body.Length > 0)
        {
            ack = new Frame(FlagResponse, incoming.Opcode, [0x00, incoming.Body[0]]);
            return true;
        }
        return false;
    }

    /// <summary>Attempts to extract a left/right/case battery report from a device-info response frame.</summary>
    public static bool TryParseDeviceInfoBattery(
        Frame frame,
        byte expectedSequence,
        out SplitBatteryReport? report,
        out string? error)
    {
        report = null;
        error = null;

        if (frame.Opcode != OpcodeGetDeviceInfo
            || (frame.Flags & FlagCommandBit) != 0
            || frame.Body.Length < 2
            || frame.Body[1] != expectedSequence)
        {
            return false;
        }

        if (frame.Body[0] != 0)
        {
            error = "The earbuds rejected the device information request.";
            return true;
        }

        if (!Attributes.TryParse(frame.Body.AsSpan(2), out var fields))
        {
            error = "The earbuds returned an unrecognized response.";
            return true;
        }

        if (!fields.TryGetValue(AttributeBatteryTriple, out var battery) || battery.Length < 3)
        {
            error = "Control channel responded; separate battery levels were not reported.";
            return true;
        }

        report = new SplitBatteryReport(
            Attributes.DecodeBatteryReading(battery[0]),
            Attributes.DecodeBatteryReading(battery[1]),
            Attributes.DecodeBatteryReading(battery[2]));
        return true;
    }
}
