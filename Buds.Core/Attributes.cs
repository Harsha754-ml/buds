namespace Buds.Core;

/// <summary>Decoded single battery slot with optional percentage and charging indicator.</summary>
public readonly record struct BatteryReading(int? Percent, bool Charging)
{
    public bool IsAvailable => Percent is not null;

    public string Format(string unavailable = "—") =>
        Percent is int p ? $"{p}%{(Charging ? " ⚡" : string.Empty)}" : unavailable;
}

/// <summary>Decoded split battery levels for left earbud, right earbud, and charging case.</summary>
public sealed record SplitBatteryReport(BatteryReading Left, BatteryReading Right, BatteryReading Case)
{
    public bool HasAny => Left.IsAvailable || Right.IsAvailable || Case.IsAvailable;

    public string FormatSummary() =>
        $"Left {Left.Format()}   ·   Right {Right.Format()}   ·   Case {Case.Format()}";
}

/// <summary>Parses bounded RCSP attribute lists without trusting device-supplied lengths.</summary>
public static class Attributes
{
    /// <summary>Parses a complete length-type-value attribute list or returns false if any entry is malformed.</summary>
    public static bool TryParse(ReadOnlySpan<byte> data, out Dictionary<byte, byte[]> attributes)
    {
        attributes = new();
        while (!data.IsEmpty)
        {
            int count = data[0];
            if (count < 1 || data.Length < count + 1)
            {
                attributes.Clear();
                return false;
            }

            byte key = data[1];
            if (attributes.ContainsKey(key))
            {
                attributes.Clear();
                return false;
            }

            byte[] value = count == 1 ? [] : data.Slice(2, count - 1).ToArray();
            attributes.Add(key, value);
            data = data[(count + 1)..];
        }
        return true;
    }

    /// <summary>Decodes the optional seven-bit percentage and charging flag. Values above 100 or 255 are unavailable.</summary>
    public static (int? Percent, bool Charging) DecodeBattery(byte value)
    {
        if (value == 255 || (value & 127) > 100) return (null, false);
        return (value & 127, (value & 128) != 0);
    }

    /// <summary>Decodes a single battery byte into a structured <see cref="BatteryReading"/>.</summary>
    public static BatteryReading DecodeBatteryReading(byte value)
    {
        var (percent, charging) = DecodeBattery(value);
        return new BatteryReading(percent, charging);
    }
}
