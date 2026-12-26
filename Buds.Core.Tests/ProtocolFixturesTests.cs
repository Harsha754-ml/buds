using System.Buffers;
using System.Text.Json;
using Buds.Core;
using Xunit;

namespace Buds.Core.Tests;

public class ProtocolFixturesTests
{
    private static string LoadFixturePath()
    {
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        while (dir != null)
        {
            var candidate = Path.Combine(dir.FullName, "shared", "test-fixtures", "rcsp-vectors.json");
            if (File.Exists(candidate)) return candidate;
            dir = dir.Parent;
        }
        throw new FileNotFoundException("Could not locate shared/test-fixtures/rcsp-vectors.json");
    }

    private static byte[] ParseHex(string hex) =>
        Convert.FromHexString(hex.Replace(" ", string.Empty));

    [Fact]
    public void DeviceInfoRequestMatchesSharedVector()
    {
        using var doc = JsonDocument.Parse(File.ReadAllText(LoadFixturePath()));
        byte[] expected = ParseHex(doc.RootElement.GetProperty("deviceInfoRequestHex").GetString()!);
        byte[] actual = FrameCodec.Encode(RcspProtocol.CreateDeviceInfoRequest(1));
        Assert.Equal(expected, actual);
    }

    [Fact]
    public void BatteryByteVectorsMatchSharedFixture()
    {
        using var doc = JsonDocument.Parse(File.ReadAllText(LoadFixturePath()));
        foreach (var vec in doc.RootElement.GetProperty("batteryByteVectors").EnumerateArray())
        {
            byte raw = vec.GetProperty("raw").GetByte();
            var expPctProp = vec.GetProperty("expectedPercent");
            int? expectedPct = expPctProp.ValueKind == JsonValueKind.Null ? null : expPctProp.GetInt32();
            bool expectedCharging = vec.GetProperty("expectedCharging").GetBoolean();

            var reading = Attributes.DecodeBatteryReading(raw);
            Assert.Equal(expectedPct, reading.Percent);
            Assert.Equal(expectedCharging, reading.Charging);
        }
    }

    [Fact]
    public void SplitBatteryFramesMatchSharedFixture()
    {
        using var doc = JsonDocument.Parse(File.ReadAllText(LoadFixturePath()));
        foreach (var tc in doc.RootElement.GetProperty("splitBatteryFrames").EnumerateArray())
        {
            byte seq = tc.GetProperty("expectedSequence").GetByte();
            var bytes = new ReadOnlySequence<byte>(ParseHex(tc.GetProperty("frameHex").GetString()!));
            Assert.True(FrameCodec.TryRead(ref bytes, out var frame));

            bool matched = RcspProtocol.TryParseDeviceInfoBattery(frame!, seq, out var report, out var error);
            Assert.True(matched);

            bool expectError = tc.GetProperty("expectedError").GetBoolean();
            if (expectError)
            {
                Assert.Null(report);
                Assert.NotNull(error);
            }
            else
            {
                Assert.Null(error);
                Assert.NotNull(report);
                Assert.Equal(ReadNullableInt(tc, "expectedLeft"), report!.Left.Percent);
                Assert.Equal(tc.GetProperty("expectedLeftCharging").GetBoolean(), report.Left.Charging);
                Assert.Equal(ReadNullableInt(tc, "expectedRight"), report.Right.Percent);
                Assert.Equal(tc.GetProperty("expectedRightCharging").GetBoolean(), report.Right.Charging);
                Assert.Equal(ReadNullableInt(tc, "expectedCase"), report.Case.Percent);
                Assert.Equal(tc.GetProperty("expectedCaseCharging").GetBoolean(), report.Case.Charging);
            }
        }
    }

    [Fact]
    public void GarbagePrefixedFrameMatchesSharedFixture()
    {
        using var doc = JsonDocument.Parse(File.ReadAllText(LoadFixturePath()));
        var gf = doc.RootElement.GetProperty("garbagePrefixedFrame");
        var buffer = new ReadOnlySequence<byte>(ParseHex(gf.GetProperty("streamHex").GetString()!));

        Assert.True(FrameCodec.TryRead(ref buffer, out var frame));
        Assert.Equal(gf.GetProperty("expectedFlags").GetByte(), frame!.Flags);
        Assert.Equal(gf.GetProperty("expectedOpcode").GetByte(), frame.Opcode);
        Assert.Equal(ParseHex(gf.GetProperty("expectedBodyHex").GetString()!), frame.Body);
    }

    [Fact]
    public void RcspGatingBlocksGenericSppDevices()
    {
        Guid sppOnly = CompatibilityRegistry.SppServiceUuid;
        Assert.False(CompatibilityRegistry.CanProbeRcsp("Generic BT Headset", [sppOnly]));
        Assert.False(CompatibilityRegistry.CanProbeRcsp("JBL Tune 770NC", [sppOnly]));
        Assert.True(CompatibilityRegistry.CanProbeRcsp("Redmi Buds 4 Active", [sppOnly]));
        Assert.True(CompatibilityRegistry.CanProbeRcsp("Unknown Earbuds", [CompatibilityRegistry.RcspServiceUuid]));
        Assert.True(CompatibilityRegistry.CanProbeRcsp("Generic BT Headset", [sppOnly], explicitLabOverride: true));
    }

    [Fact]
    public void BatteryFreshnessNeverConfusesNullWithZero()
    {
        var now = DateTimeOffset.UtcNow;
        var zeroLive = new DetailedBatteryReading("id", BatteryComponent.Aggregate, 0, false, BatterySource.OsProperty, now, now, BatteryFreshness.Live, BatteryConfidence.Standard);
        var missing = new DetailedBatteryReading("id", BatteryComponent.Case, null, null, BatterySource.RcspProtocol, now, null, BatteryFreshness.Unavailable, BatteryConfidence.Unknown);

        Assert.True(zeroLive.IsAvailable);
        Assert.Equal("0%", zeroLive.FormatValue());
        Assert.False(missing.IsAvailable);
        Assert.Equal("—", missing.FormatValue());
        Assert.Equal(BatteryFreshness.Live, zeroLive.EvaluateFreshness(now.AddSeconds(10), TimeSpan.FromMinutes(2), TimeSpan.FromMinutes(10)));
        Assert.Equal(BatteryFreshness.Stale, zeroLive.EvaluateFreshness(now.AddMinutes(15), TimeSpan.FromMinutes(2), TimeSpan.FromMinutes(10)));
        Assert.Equal(BatteryFreshness.Unavailable, missing.EvaluateFreshness(now, TimeSpan.FromMinutes(2), TimeSpan.FromMinutes(10)));
    }

    private static int? ReadNullableInt(JsonElement element, string name)
    {
        var prop = element.GetProperty(name);
        return prop.ValueKind == JsonValueKind.Null ? null : prop.GetInt32();
    }
}
