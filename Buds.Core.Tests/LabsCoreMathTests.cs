using Buds.Core.Labs;
using Xunit;

namespace Buds.Core.Tests;

public class LabsCoreMathTests
{
    [Fact]
    public void FftPeakMatchesKnownSineWave()
    {
        const int n = 1024;
        const double sr = 1024.0;
        const double freq = 100.0;
        var re = new double[n];
        var im = new double[n];
        var w = LabsCoreMath.BuildWindow(n, LabWindowFunction.Hann);
        for (var i = 0; i < n; i++)
            re[i] = Math.Sin(2.0 * Math.PI * freq * i / sr) * w[i];

        LabsCoreMath.FftInPlace(re, im);

        var bestBin = 0;
        var bestMag = -1.0;
        for (var k = 1; k < n / 2; k++)
        {
            var mag = Math.Sqrt(re[k] * re[k] + im[k] * im[k]);
            if (mag > bestMag) { bestMag = mag; bestBin = k; }
        }
        Assert.Equal(100, bestBin);
    }

    [Fact]
    public void AllBiquadTypesAreStableAndPeakingBoostsAtCutoff()
    {
        foreach (LabBiquadType type in Enum.GetValues<LabBiquadType>())
        {
            var c = LabsCoreMath.DesignBiquad(type, 1000.0, 48000.0, 1.0, 6.0);
            Assert.True(c.IsStable, $"Expected {type} biquad to be stable");
        }
        var peak = LabsCoreMath.DesignBiquad(LabBiquadType.Peaking, 1000.0, 48000.0, 1.2, 6.0);
        Assert.InRange(peak.MagnitudeDbAt(1000.0, 48000.0), 5.8, 6.2);
    }

    [Fact]
    public void SabineRt60AndDeterministicNoiseBehaveCorrectly()
    {
        var rt = LabsCoreMath.SabineRt60(5.0, 4.0, 2.8, 0.25);
        Assert.InRange(rt, 0.35, 0.45);
        Assert.Equal(LabsCoreMath.DeterministicNoise(7, 13, 1337), LabsCoreMath.DeterministicNoise(7, 13, 1337));
        Assert.NotEqual(LabsCoreMath.DeterministicNoise(7, 13, 1337), LabsCoreMath.DeterministicNoise(7, 13, 1338));
    }

    [Fact]
    public void PlyHeaderValidatorAcceptsValidAndRejectsInvalid()
    {
        var good = "ply\nformat ascii 1.0\nelement vertex 10\nproperty float x\nproperty float y\nproperty float z\nend_header\n";
        var res = LabsCoreMath.ValidatePlyHeader(good);
        Assert.True(res.IsValid);
        Assert.Equal(10, res.VertexCount);
        Assert.False(LabsCoreMath.ValidatePlyHeader("not a ply").IsValid);
        Assert.False(LabsCoreMath.ValidatePlyHeader("ply\nformat ascii 1.0\nend_header\n").IsValid);
    }
}
