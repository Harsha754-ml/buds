namespace Buds.Core;

public enum DeviceCategory
{
    Earbuds,
    Headphones,
    Headset,
    Speaker,
    HearingDevice,
    NonAudio
}

public enum ConnectionState
{
    BluetoothUnavailable,
    BluetoothDisabled,
    PermissionDenied,
    Disconnected,
    Connecting,
    Connected
}

public enum AudioRouteKind
{
    Unknown,
    None,
    BuiltInSpeaker,
    Wired,
    BluetoothMedia,
    BluetoothCommunication,
    UsbAudio
}

public enum BatteryComponent
{
    Aggregate,
    Left,
    Right,
    Case,
    Unknown
}

public enum BatterySource
{
    OsProperty,
    OsHfpNode,
    OsEvent,
    BleBatteryService,
    RcspProtocol,
    Unknown
}

public enum BatteryFreshness
{
    Live,
    Recent,
    Stale,
    Unavailable
}

public enum BatteryConfidence
{
    Verified,
    Standard,
    Cached,
    Experimental,
    Unknown
}

public enum CapabilityStatus
{
    Verified,
    Available,
    Experimental,
    Unknown,
    Unsupported
}

public enum SupportLevel
{
    HardwareVerified,
    ProtocolVerified,
    Experimental,
    Unsupported,
    Unknown
}

public enum ProbeStage
{
    Idle,
    InspectingDevice,
    ReadingStandardBattery,
    CheckingSupportedServices,
    ReadingVerifiedProtocol,
    Completed,
    TimedOut,
    Unsupported,
    Cancelled
}

public sealed record DeviceIdentity(string Id, string Address, string Name, string BrandLabel, DeviceCategory Category);

public sealed record DetailedBatteryReading(
    string DeviceId,
    BatteryComponent Component,
    int? Percent,
    bool? Charging,
    BatterySource Source,
    DateTimeOffset ObservedAt,
    DateTimeOffset? MeasuredAt,
    BatteryFreshness Freshness,
    BatteryConfidence Confidence)
{
    public bool IsAvailable => Percent is >= 0 and <= 100;

    public string FormatValue(string unavailable = "—") =>
        Percent is int p ? $"{p}%{(Charging == true ? " ⚡" : string.Empty)}" : unavailable;

    public BatteryFreshness EvaluateFreshness(DateTimeOffset now, TimeSpan recentWindow, TimeSpan staleWindow)
    {
        if (!IsAvailable) return BatteryFreshness.Unavailable;
        var age = now - (MeasuredAt ?? ObservedAt);
        if (age <= recentWindow) return BatteryFreshness.Live;
        if (age <= staleWindow) return BatteryFreshness.Recent;
        return BatteryFreshness.Stale;
    }
}

public sealed record DeviceCapabilities(
    CapabilityStatus AggregateBattery = CapabilityStatus.Unknown,
    CapabilityStatus SplitBattery = CapabilityStatus.Unknown,
    CapabilityStatus CaseBattery = CapabilityStatus.Unknown,
    CapabilityStatus ChargingStatus = CapabilityStatus.Unknown,
    CapabilityStatus NoiseControl = CapabilityStatus.Unsupported,
    CapabilityStatus TouchControls = CapabilityStatus.Unsupported,
    CapabilityStatus InEarDetection = CapabilityStatus.Unsupported,
    CapabilityStatus HardwareEqualizer = CapabilityStatus.Unsupported,
    CapabilityStatus SystemEqualizer = CapabilityStatus.Available,
    CapabilityStatus RouteLocatorSound = CapabilityStatus.Available,
    CapabilityStatus NativeLocate = CapabilityStatus.Unsupported,
    CapabilityStatus Diagnostics = CapabilityStatus.Available);

public sealed record DeviceDiagnosticEntry(DateTimeOffset Timestamp, string Tag, string Message);

public sealed record CompatibilityEntry(
    string Id,
    string Manufacturer,
    string Model,
    IReadOnlyList<string> MatchPatterns,
    SupportLevel SupportLevel,
    bool RcspSupported,
    string Transport,
    string KnownLimitations);

/// <summary>
/// Explicit model compatibility registry and protocol-gating helper.
/// Prevents sending proprietary RCSP frames to arbitrary generic SPP devices.
/// </summary>
public static class CompatibilityRegistry
{
    public static readonly Guid RcspServiceUuid = new("0000fd2d-0000-1000-8000-00805f9b34fb");
    public static readonly Guid SppServiceUuid = new("00001101-0000-1000-8000-00805f9b34fb");

    public static readonly IReadOnlyList<CompatibilityEntry> Entries =
    [
        new(
            "xiaomi-redmi-buds-4-active",
            "Xiaomi / Redmi",
            "Redmi Buds 4 Active",
            ["redmi buds 4 active"],
            SupportLevel.Experimental,
            RcspSupported: true,
            "RFCOMM RCSP (0000fd2d) + OS HFP / Battery",
            "Initial hardware-verification target. ANC and vendor EQ are not implemented."),
        new(
            "xiaomi-generic-rcsp",
            "Xiaomi / Redmi / POCO",
            "RCSP-compatible series",
            ["redmi buds", "xiaomi buds", "poco pods", "poco buds", "mi true wireless"],
            SupportLevel.Experimental,
            RcspSupported: false,
            "RFCOMM RCSP (0000fd2d) when advertised",
            "Only probes RCSP when UUID 0000fd2d is advertised or explicitly enabled in Protocol Lab."),
        new(
            "samsung-galaxy-buds",
            "Samsung",
            "Galaxy Buds series",
            ["galaxy buds"],
            SupportLevel.Unknown,
            RcspSupported: false,
            "OS HFP / BLE Battery Service",
            "Proprietary Samsung protocol is not implemented (GalaxyBudsClient is GPL-3.0; not copied)."),
        new(
            "apple-airpods",
            "Apple",
            "AirPods series",
            ["airpods"],
            SupportLevel.Unknown,
            RcspSupported: false,
            "OS HFP / BLE Battery Service",
            "Continuity BLE passive decoding is not yet implemented."),
        new(
            "nothing-cmf",
            "Nothing / CMF",
            "Ear / CMF Buds series",
            ["nothing ear", "cmf buds"],
            SupportLevel.Unknown,
            RcspSupported: false,
            "OS HFP / Fast Pair-derived OS battery",
            "Proprietary control protocol is not implemented."),
        new(
            "sony-headphones",
            "Sony",
            "WH / WF / LinkBuds series",
            ["wh-1000", "wf-1000", "linkbuds", "sony "],
            SupportLevel.Unknown,
            RcspSupported: false,
            "OS HFP / BLE Battery Service",
            "Proprietary Sony MDR protocol is not implemented."),
        new(
            "generic-os-bluetooth",
            "Generic",
            "HFP / A2DP / BLE Audio Device",
            [],
            SupportLevel.ProtocolVerified,
            RcspSupported: false,
            "OS Bluetooth / CoreAudio / AudioManager",
            "Standard aggregate battery & audio controls when exposed by OS and firmware."),
    ];

    public static CompatibilityEntry Match(string? deviceName)
    {
        if (!string.IsNullOrWhiteSpace(deviceName))
        {
            foreach (var entry in Entries)
            {
                foreach (string pattern in entry.MatchPatterns)
                {
                    if (deviceName.Contains(pattern, StringComparison.OrdinalIgnoreCase))
                        return entry;
                }
            }
        }
        return Entries[^1];
    }

    /// <summary>
    /// Strict safety gate: never send RCSP frames to arbitrary generic SPP devices.
    /// </summary>
    public static bool CanProbeRcsp(string? deviceName, IReadOnlyCollection<Guid> advertisedUuids, bool explicitLabOverride = false)
    {
        if (explicitLabOverride) return true;
        if (advertisedUuids.Contains(RcspServiceUuid)) return true;
        return Match(deviceName).RcspSupported;
    }

    /// <summary>Redacts MAC addresses and optional personal device names for safe diagnostic export.</summary>
    public static string RedactIdentifier(string value, bool redact)
    {
        if (!redact || string.IsNullOrEmpty(value)) return value;
        if (value.Length >= 8)
            return $"{value[..2]}:**:**:**:{value[^2..]}";
        return "[REDACTED]";
    }
}
