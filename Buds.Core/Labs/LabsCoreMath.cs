namespace Buds.Core.Labs;

public enum LabWindowFunction { Rectangular, Hann, Hamming, Blackman }
public enum LabBiquadType { LowPass, HighPass, BandPass, Notch, LowShelf, HighShelf, Peaking }

public sealed record LabBiquadCoeffs(double B0, double B1, double B2, double A1, double A2)
{
    public bool IsStable =>
        double.IsFinite(B0) && double.IsFinite(B1) && double.IsFinite(B2) &&
        double.IsFinite(A1) && double.IsFinite(A2) &&
        Math.Abs(A2) < 1.0 && Math.Abs(A1) < (1.0 + A2);

    public double MagnitudeDbAt(double freqHz, double sampleRateHz)
    {
        var omega = Math.Clamp(2.0 * Math.PI * freqHz / sampleRateHz, 0.0, Math.PI);
        var c1 = Math.Cos(omega);
        var s1 = -Math.Sin(omega);
        var c2 = Math.Cos(2.0 * omega);
        var s2 = -Math.Sin(2.0 * omega);

        var numRe = B0 + B1 * c1 + B2 * c2;
        var numIm = B1 * s1 + B2 * s2;
        var denRe = 1.0 + A1 * c1 + A2 * c2;
        var denIm = A1 * s1 + A2 * s2;
        var denSq = denRe * denRe + denIm * denIm;
        if (denSq < 1e-24) return 0.0;
        var re = (numRe * denRe + numIm * denIm) / denSq;
        var im = (numIm * denRe - numRe * denIm) / denSq;
        var mag = Math.Max(1e-12, Math.Sqrt(re * re + im * im));
        return 20.0 * Math.Log10(mag);
    }
}

public sealed record PlyHeaderInfo(bool IsValid, string Format, int VertexCount, bool HasXyz, string Error);

/// <summary>
/// Cross-platform portable scientific math shared with Windows Buds companion and verified by xUnit.
/// Mirrors Buds.Android Kotlin engines identically.
/// </summary>
public static class LabsCoreMath
{
    public static double[] BuildWindow(int size, LabWindowFunction type)
    {
        var w = new double[size];
        if (size <= 1)
        {
            if (size == 1) w[0] = 1.0;
            return w;
        }
        var denom = size - 1.0;
        for (var i = 0; i < size; i++)
        {
            var r = i / denom;
            w[i] = type switch
            {
                LabWindowFunction.Rectangular => 1.0,
                LabWindowFunction.Hann => 0.5 * (1.0 - Math.Cos(2.0 * Math.PI * r)),
                LabWindowFunction.Hamming => 0.54 - 0.46 * Math.Cos(2.0 * Math.PI * r),
                LabWindowFunction.Blackman => 0.42 - 0.5 * Math.Cos(2.0 * Math.PI * r) + 0.08 * Math.Cos(4.0 * Math.PI * r),
                _ => 1.0
            };
        }
        return w;
    }

    public static void FftInPlace(double[] real, double[] imag, bool inverse = false)
    {
        var n = real.Length;
        if (n <= 0 || (n & (n - 1)) != 0 || imag.Length != n)
            throw new ArgumentException("FFT size must be a power of 2.");

        var j = 0;
        for (var i = 1; i < n; i++)
        {
            var bit = n >> 1;
            while ((j & bit) != 0)
            {
                j ^= bit;
                bit >>= 1;
            }
            j ^= bit;
            if (i < j)
            {
                (real[i], real[j]) = (real[j], real[i]);
                (imag[i], imag[j]) = (imag[j], imag[i]);
            }
        }

        var sign = inverse ? 1.0 : -1.0;
        for (var len = 2; len <= n; len <<= 1)
        {
            var half = len >> 1;
            var angle = sign * (2.0 * Math.PI / len);
            var wStepRe = Math.Cos(angle);
            var wStepIm = Math.Sin(angle);
            for (var start = 0; start < n; start += len)
            {
                double wRe = 1.0, wIm = 0.0;
                for (var k = 0; k < half; k++)
                {
                    var uRe = real[start + k];
                    var uIm = imag[start + k];
                    var vIdx = start + k + half;
                    var vRe = real[vIdx] * wRe - imag[vIdx] * wIm;
                    var vIm = real[vIdx] * wIm + imag[vIdx] * wRe;
                    real[start + k] = uRe + vRe;
                    imag[start + k] = uIm + vIm;
                    real[vIdx] = uRe - vRe;
                    imag[vIdx] = uIm - vIm;
                    var nextRe = wRe * wStepRe - wIm * wStepIm;
                    wIm = wRe * wStepIm + wIm * wStepRe;
                    wRe = nextRe;
                }
            }
        }

        if (inverse)
        {
            var inv = 1.0 / n;
            for (var i = 0; i < n; i++) { real[i] *= inv; imag[i] *= inv; }
        }
    }

    public static LabBiquadCoeffs DesignBiquad(LabBiquadType type, double cutoffHz, double sampleRateHz, double q = 0.7071, double gainDb = 0.0)
    {
        var sr = Math.Max(8000.0, sampleRateHz);
        var fc = Math.Clamp(cutoffHz, 10.0, sr * 0.49);
        var safeQ = Math.Clamp(q, 0.1, 20.0);
        var w0 = 2.0 * Math.PI * fc / sr;
        var cosW = Math.Cos(w0);
        var sinW = Math.Sin(w0);
        var alpha = sinW / (2.0 * safeQ);
        var a = Math.Pow(10.0, Math.Clamp(gainDb, -24.0, 24.0) / 40.0);

        double b0 = 1, b1 = 0, b2 = 0, a0 = 1, a1 = 0, a2 = 0;
        switch (type)
        {
            case LabBiquadType.LowPass:
                b0 = (1 - cosW) / 2; b1 = 1 - cosW; b2 = b0;
                a0 = 1 + alpha; a1 = -2 * cosW; a2 = 1 - alpha;
                break;
            case LabBiquadType.HighPass:
                b0 = (1 + cosW) / 2; b1 = -(1 + cosW); b2 = b0;
                a0 = 1 + alpha; a1 = -2 * cosW; a2 = 1 - alpha;
                break;
            case LabBiquadType.BandPass:
                b0 = alpha; b1 = 0; b2 = -alpha;
                a0 = 1 + alpha; a1 = -2 * cosW; a2 = 1 - alpha;
                break;
            case LabBiquadType.Notch:
                b0 = 1; b1 = -2 * cosW; b2 = 1;
                a0 = 1 + alpha; a1 = -2 * cosW; a2 = 1 - alpha;
                break;
            case LabBiquadType.Peaking:
                b0 = 1 + alpha * a; b1 = -2 * cosW; b2 = 1 - alpha * a;
                a0 = 1 + alpha / a; a1 = -2 * cosW; a2 = 1 - alpha / a;
                break;
            case LabBiquadType.LowShelf:
            {
                var k = 2 * Math.Sqrt(a) * alpha;
                b0 = a * ((a + 1) - (a - 1) * cosW + k);
                b1 = 2 * a * ((a - 1) - (a + 1) * cosW);
                b2 = a * ((a + 1) - (a - 1) * cosW - k);
                a0 = (a + 1) + (a - 1) * cosW + k;
                a1 = -2 * ((a - 1) + (a + 1) * cosW);
                a2 = (a + 1) + (a - 1) * cosW - k;
                break;
            }
            case LabBiquadType.HighShelf:
            {
                var k = 2 * Math.Sqrt(a) * alpha;
                b0 = a * ((a + 1) + (a - 1) * cosW + k);
                b1 = -2 * a * ((a - 1) + (a + 1) * cosW);
                b2 = a * ((a + 1) + (a - 1) * cosW - k);
                a0 = (a + 1) - (a - 1) * cosW + k;
                a1 = 2 * ((a - 1) - (a + 1) * cosW);
                a2 = (a + 1) - (a - 1) * cosW - k;
                break;
            }
        }
        return new LabBiquadCoeffs(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0);
    }

    public static double SabineRt60(double lengthM, double widthM, double heightM, double absorption)
    {
        var vol = Math.Max(0.1, lengthM * widthM * heightM);
        var area = 2.0 * (lengthM * widthM + lengthM * heightM + widthM * heightM);
        var a = Math.Clamp(absorption, 0.03, 0.99);
        return 0.161 * vol / (area * a);
    }

    public static float DeterministicNoise(int ix, int iy, int seed)
    {
        unchecked
        {
            var h = ix * 374761393 + iy * 668265263 + seed * 1442695041;
            h = (h ^ (h >> 13)) * 1274126177;
            h ^= h >> 16;
            return (h & 0x7FFFFFFF) / 2147483647f;
        }
    }

    public static PlyHeaderInfo ValidatePlyHeader(string text)
    {
        if (string.IsNullOrWhiteSpace(text)) return new(false, "", 0, false, "Empty PLY.");
        var lines = text.Split('\n').Select(l => l.Trim()).Where(l => l.Length > 0).ToList();
        if (lines.Count == 0 || lines[0] != "ply") return new(false, "", 0, false, "Missing ply magic.");
        string format = "";
        int vertices = 0;
        bool inVertex = false;
        bool hasX = false, hasY = false, hasZ = false, hasEnd = false;
        foreach (var line in lines)
        {
            if (line == "end_header") { hasEnd = true; break; }
            var parts = line.Split(' ', StringSplitOptions.RemoveEmptyEntries);
            if (parts[0] == "format" && parts.Length > 1) format = parts[1];
            else if (parts[0] == "element")
            {
                inVertex = parts.Length > 2 && parts[1] == "vertex";
                if (inVertex) int.TryParse(parts[2], out vertices);
            }
            else if (parts[0] == "property" && inVertex && parts.Length >= 3)
            {
                if (parts[2] == "x") hasX = true;
                if (parts[2] == "y") hasY = true;
                if (parts[2] == "z") hasZ = true;
            }
        }
        if (!hasEnd) return new(false, format, vertices, hasX && hasY && hasZ, "Missing end_header.");
        if (vertices <= 0) return new(false, format, vertices, hasX && hasY && hasZ, "Zero vertices.");
        if (!(hasX && hasY && hasZ)) return new(false, format, vertices, false, "Missing x/y/z.");
        return new(true, format, vertices, true, "");
    }
}
