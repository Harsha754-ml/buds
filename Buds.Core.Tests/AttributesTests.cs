using Buds.Core;
using Xunit;
namespace Buds.Core.Tests;
public class AttributesTests
{
    [Fact] public void ParsesAndRejectsTruncated() { Assert.True(Attributes.TryParse(new byte[] { 3, 7, 50, 60 }, out var fields)); Assert.Equal(new byte[] { 50, 60 }, fields[7]); Assert.False(Attributes.TryParse(new byte[] { 3, 7, 50 }, out _)); }
    [Fact] public void BatterySentinelAndCharging() { Assert.Null(Attributes.DecodeBattery(255).Percent); Assert.Equal((50, true), Attributes.DecodeBattery(178)); Assert.Null(Attributes.DecodeBattery(101).Percent); }
}
