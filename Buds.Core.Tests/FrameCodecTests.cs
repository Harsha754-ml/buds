using System.Buffers;
using Buds.Core;
using Xunit;

namespace Buds.Core.Tests;

public class FrameCodecTests
{
    private static readonly byte[] Sample = FrameCodec.Encode(new Frame(0xc0, 2, [1, 2, 3]));

    [Fact]
    public void SplitFrameIsRetained()
    {
        var partial = new ReadOnlySequence<byte>(Sample[..5]);
        Assert.False(FrameCodec.TryRead(ref partial, out _));
        Assert.Equal(5, partial.Length);

        var full = new ReadOnlySequence<byte>(Sample);
        Assert.True(FrameCodec.TryRead(ref full, out var frame));
        Assert.Equal([1, 2, 3], frame!.Body);
    }

    [Fact]
    public void EmptyBodyFrameRoundTrips()
    {
        var encoded = FrameCodec.Encode(new Frame(0x00, 0x0e, []));
        var buffer = new ReadOnlySequence<byte>(encoded);
        Assert.True(FrameCodec.TryRead(ref buffer, out var frame));
        Assert.Empty(frame!.Body);
        Assert.Equal(0x0e, frame.Opcode);
        Assert.True(buffer.IsEmpty);
    }

    [Fact]
    public void ConsecutiveFramesAreReadSeparately()
    {
        var buffer = new ReadOnlySequence<byte>(Sample.Concat(Sample).ToArray());
        Assert.True(FrameCodec.TryRead(ref buffer, out _));
        Assert.True(FrameCodec.TryRead(ref buffer, out _));
        Assert.True(buffer.IsEmpty);
    }

    [Fact]
    public void GarbageIsSkippedIncludingLeadingPartialPreamble()
    {
        var buffer = new ReadOnlySequence<byte>(new byte[] { 1, 2, 0xfe, 0xfe, 0xdc }.Concat(Sample).ToArray());
        Assert.True(FrameCodec.TryRead(ref buffer, out var frame));
        Assert.Equal(2, frame!.Opcode);
    }

    [Fact]
    public void GarbageWithoutPreambleIsCleared()
    {
        var buffer = new ReadOnlySequence<byte>([1, 2, 3, 4, 5, 6, 7, 8]);
        Assert.False(FrameCodec.TryRead(ref buffer, out _));
        Assert.True(buffer.IsEmpty);
    }

    [Fact]
    public void OversizeHeaderIsSkipped()
    {
        var buffer = new ReadOnlySequence<byte>(new byte[] { 0xfe, 0xdc, 0xba, 0, 0, 0xff, 0xff }.Concat(Sample).ToArray());
        Assert.True(FrameCodec.TryRead(ref buffer, out _));
    }

    [Fact]
    public void BadTerminatorIsSkipped()
    {
        var bad = Sample.ToArray();
        bad[^1] = 0;
        var buffer = new ReadOnlySequence<byte>(bad.Concat(Sample).ToArray());
        Assert.True(FrameCodec.TryRead(ref buffer, out _));
        Assert.True(buffer.IsEmpty);
    }

    [Fact]
    public void SequenceWrapsWithoutZero()
    {
        var sn = new SequenceNumbers();
        for (int i = 1; i <= 255; i++) Assert.Equal((byte)i, sn.Next());
        Assert.Equal(1, sn.Next());
    }

    [Fact]
    public void RejectsOversizeEncoding() =>
        Assert.Throws<ArgumentOutOfRangeException>(() => FrameCodec.Encode(new Frame(0, 0, new byte[513])));

    [Fact]
    public void MultiSegmentSequenceReadsFrameCleanly()
    {
        var first = new Segment(Sample[..4]);
        var last = first.Append(Sample[4..]);
        var sequence = new ReadOnlySequence<byte>(first, 0, last, last.Memory.Length);
        Assert.True(FrameCodec.TryRead(ref sequence, out var frame));
        Assert.Equal([1, 2, 3], frame!.Body);
        Assert.True(sequence.IsEmpty);
    }

    private sealed class Segment : ReadOnlySequenceSegment<byte>
    {
        public Segment(byte[] memory) => Memory = memory;
        public Segment Append(byte[] memory)
        {
            var next = new Segment(memory) { RunningIndex = RunningIndex + Memory.Length };
            Next = next;
            return next;
        }
    }
}
