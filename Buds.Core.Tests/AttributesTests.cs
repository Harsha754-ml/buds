using Buds.Core;
using Xunit;

namespace Buds.Core.Tests;

public class AttributesTests
{
    [Fact]
    public void ParsesMultipleEntriesAndRejectsTruncated()
    {
        Assert.True(Attributes.TryParse([3, 7, 50, 60, 1, 9], out var fields));
        Assert.Equal([50, 60], fields[7]);
        Assert.Empty(fields[9]);
        Assert.False(Attributes.TryParse([3, 7, 50], out var failed));
        Assert.Empty(failed);
    }

    [Fact]
    public void RejectsDuplicateKeysAndZeroLength()
    {
        Assert.False(Attributes.TryParse([2, 7, 50, 2, 7, 60], out var dup));
        Assert.Empty(dup);
        Assert.False(Attributes.TryParse([0, 7], out _));
    }

    [Fact]
    public void BatterySentinelChargingAndBoundaries()
    {
        Assert.Null(Attributes.DecodeBattery(255).Percent);
        Assert.Equal((50, true), Attributes.DecodeBattery(178));
        Assert.Equal((0, false), Attributes.DecodeBattery(0));
        Assert.Equal((100, false), Attributes.DecodeBattery(100));
        Assert.Equal((100, true), Attributes.DecodeBattery(228));
        Assert.Null(Attributes.DecodeBattery(101).Percent);
        Assert.Equal("50% ⚡", Attributes.DecodeBatteryReading(178).Format());
        Assert.Equal("—", Attributes.DecodeBatteryReading(255).Format());
    }
}
