namespace Buds.Core;

/// <summary>Classifies Bluetooth audio devices universally across all earphone and headphone brands.</summary>
public static class DeviceClassifier
{
    private const uint AudioVideoMajorClass = 0x04;

    private static readonly string[] AudioKeywords =
    [
        // Generic earphone/headphone nouns
        "bud", "earbud", "earphone", "headphone", "headset", "pod", "airpod",
        "tws", "audio", "sound", "wireless", "neckband", "anc", "studio",
        "in-ear", "over-ear", "freebud", "livebud", "pixel bud", "linkbud",
        // Popular brands (for devices that omit CoD audio major class)
        "redmi", "xiaomi", "poco", "mi true", "mi ear",
        "apple", "beats", "powerbeats", "solo",
        "samsung", "galaxy", "akg",
        "sony", "wh-", "wf-", "wi-", "linkbuds",
        "bose", "quietcomfort", "qc", "soundlink",
        "sennheiser", "momentum",
        "jbl", "tune", "wave", "live ", "tour", "reflect",
        "oneplus", "nord bud", "bullets",
        "nothing", "cmf",
        "realme", "oppo", "enco", "vivo",
        "anker", "soundcore", "liberty", "life ", "space ",
        "boat", "airdopes", "rockerz", "nirvana",
        "noise", "boult", "mivi", "ptrons", "ptron", "triggr",
        "jabra", "elite", "evolve",
        "marshall", "minor", "motif", "major ",
        "huawei", "honor", "edifier", "moondrop", "kz ", "fiio", "audio-technica",
        "skullcandy", "razer", "hyperx", "steelseries", "corsair", "logitech", "shokz",
    ];

    /// <summary>
    /// Returns true if the device appears to be an earphone, headphone, or audio accessory
    /// based on Bluetooth Class of Device or name heuristics.
    /// </summary>
    public static bool IsLikelyAudioDevice(string? name, uint? majorDeviceClass = null, bool hasAudioService = false)
    {
        if (hasAudioService) return true;
        if (majorDeviceClass == AudioVideoMajorClass) return true;
        if (string.IsNullOrWhiteSpace(name)) return false;

        foreach (string keyword in AudioKeywords)
        {
            if (name.Contains(keyword, StringComparison.OrdinalIgnoreCase))
                return true;
        }
        return false;
    }

    /// <summary>Returns a concise display badge for the detected brand family, or "Universal Audio".</summary>
    public static string DetectBrandLabel(string? name)
    {
        if (string.IsNullOrWhiteSpace(name)) return "Universal Audio";
        if (ContainsAny(name, "redmi", "xiaomi", "poco", "mi true", "mi ear")) return "Xiaomi / Redmi";
        if (ContainsAny(name, "airpod", "beats", "powerbeats")) return "Apple / Beats";
        if (ContainsAny(name, "galaxy", "samsung")) return "Samsung Galaxy";
        if (ContainsAny(name, "sony", "wh-", "wf-", "linkbud")) return "Sony Audio";
        if (ContainsAny(name, "nothing", "cmf")) return "Nothing / CMF";
        if (ContainsAny(name, "oneplus", "bullets")) return "OnePlus";
        if (ContainsAny(name, "realme")) return "realme";
        if (ContainsAny(name, "oppo", "enco")) return "OPPO";
        if (ContainsAny(name, "bose", "quietcomfort")) return "Bose";
        if (ContainsAny(name, "sennheiser", "momentum")) return "Sennheiser";
        if (ContainsAny(name, "jbl")) return "JBL";
        if (ContainsAny(name, "soundcore", "anker")) return "Soundcore";
        if (ContainsAny(name, "boat", "airdopes", "rockerz")) return "boAt";
        if (ContainsAny(name, "noise")) return "Noise";
        if (ContainsAny(name, "jabra")) return "Jabra";
        if (ContainsAny(name, "pixel bud")) return "Google Pixel";
        if (ContainsAny(name, "huawei", "freebud")) return "Huawei";
        if (ContainsAny(name, "marshall")) return "Marshall";
        if (ContainsAny(name, "skullcandy")) return "Skullcandy";
        if (ContainsAny(name, "edifier")) return "Edifier";
        return "Universal Audio";
    }

    /// <summary>True if the device is likely to support Xiaomi/RCSP RFCOMM split-battery commands.</summary>
    public static bool SupportsRcspHint(string? name) =>
        !string.IsNullOrWhiteSpace(name)
        && ContainsAny(name, "redmi", "xiaomi", "poco", "mi true", "mi ear");

    private static bool ContainsAny(string source, params string[] terms)
    {
        foreach (string term in terms)
        {
            if (source.Contains(term, StringComparison.OrdinalIgnoreCase))
                return true;
        }
        return false;
    }
}
