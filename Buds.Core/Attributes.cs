namespace Buds.Core;

/// <summary>Parses bounded RCSP attribute lists without trusting device-supplied lengths.</summary>
public static class Attributes
{
    /// <summary>Parses a complete attribute list or returns false if any entry is malformed.</summary>
    public static bool TryParse(ReadOnlySpan<byte> data, out Dictionary<byte, byte[]> attributes)
    {
        attributes = new();
        while (!data.IsEmpty)
        {
            int count = data[0];
            if (count < 1 || data.Length < count + 1 || attributes.ContainsKey(data[1])) { attributes.Clear(); return false; }
            attributes.Add(data[1], data.Slice(2, count - 1).ToArray());
            data = data[(count + 1)..];
        }
        return true;
    }
    /// <summary>Decodes the optional seven-bit percentage and charging flag. Values above 100 are unavailable.</summary>
    public static (int? Percent, bool Charging) DecodeBattery(byte value)
    {
        if (value == 255 || (value & 127) > 100) return (null, false);
        return (value & 127, (value & 128) != 0);
    }
}
