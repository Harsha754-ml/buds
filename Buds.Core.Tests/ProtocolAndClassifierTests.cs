using Buds.Core;
using Xunit;

namespace Buds.Core.Tests;

public class ProtocolAndClassifierTests
{
    [Fact]
    public void RcspParsesSplitBatteryReport()
    {
        // status=0, seq=1, attr len=4 type=7 value=[80, 208 (80%+chg), 255 (unavailable)]
        var response = new Frame(0x00, RcspProtocol.OpcodeGetDeviceInfo, [0, 1, 4, 7, 80, 208, 255]);
        Assert.True(RcspProtocol.TryParseDeviceInfoBattery(response, 1, out var report, out var error));
        Assert.Null(error);
        Assert.NotNull(report);
        Assert.Equal(80, report!.Left.Percent);
        Assert.False(report.Left.Charging);
        Assert.Equal(80, report.Right.Percent);
        Assert.True(report.Right.Charging);
        Assert.False(report.Case.IsAvailable);
        Assert.True(report.HasAny);
    }

    [Fact]
    public void RcspRejectsWrongSequenceOrErrorStatus()
    {
        var wrongSeq = new Frame(0x00, RcspProtocol.OpcodeGetDeviceInfo, [0, 2, 4, 7, 50, 50, 50]);
        Assert.False(RcspProtocol.TryParseDeviceInfoBattery(wrongSeq, 1, out _, out _));

        var rejected = new Frame(0x00, RcspProtocol.OpcodeGetDeviceInfo, [1, 1]);
        Assert.True(RcspProtocol.TryParseDeviceInfoBattery(rejected, 1, out var report, out var error));
        Assert.Null(report);
        Assert.NotNull(error);
    }

    [Fact]
    public void RcspBuildsNotificationAck()
    {
        var incoming = new Frame(RcspProtocol.FlagCommandBit, RcspProtocol.OpcodeSysInfoNotify, [42, 1, 2]);
        Assert.True(RcspProtocol.TryCreateNotificationAck(incoming, out var ack));
        Assert.Equal(RcspProtocol.FlagResponse, ack!.Flags);
        Assert.Equal([0, 42], ack.Body);

        var nonNotify = new Frame(0x00, RcspProtocol.OpcodeGetDeviceInfo, [1]);
        Assert.False(RcspProtocol.TryCreateNotificationAck(nonNotify, out _));
    }

    [Theory]
    [InlineData("Redmi Buds 4 Active", "Xiaomi / Redmi", true)]
    [InlineData("AirPods Pro (2nd gen)", "Apple / Beats", true)]
    [InlineData("Galaxy Buds2 Pro", "Samsung Galaxy", true)]
    [InlineData("WH-1000XM5", "Sony Audio", true)]
    [InlineData("Nothing Ear (a)", "Nothing / CMF", true)]
    [InlineData("OnePlus Buds 3", "OnePlus", true)]
    [InlineData("boAt Airdopes 141", "boAt", true)]
    [InlineData("JBL Tune 770NC", "JBL", true)]
    [InlineData("Soundcore Liberty 4", "Soundcore", true)]
    [InlineData("Generic BT Speaker", "Universal Audio", false)]
    public void ClassifierDetectsUniversalBrandsAndRcspHint(string name, string expectedBrand, bool expectedAudio)
    {
        Assert.Equal(expectedBrand, DeviceClassifier.DetectBrandLabel(name));
        Assert.Equal(expectedAudio, DeviceClassifier.IsLikelyAudioDevice(name));
    }

    [Fact]
    public void ClassifierAcceptsAudioMajorClassRegardlessOfName()
    {
        Assert.True(DeviceClassifier.IsLikelyAudioDevice("My Renamed Device", majorDeviceClass: 0x04));
        Assert.True(DeviceClassifier.IsLikelyAudioDevice("Mystery Box", hasAudioService: true));
    }
}
