using System.Buffers;

namespace Buds.Core;

/// <summary>A frame containing the flags, opcode and opaque body of an RCSP message.</summary>
public sealed record Frame(byte Flags, byte Opcode, byte[] Body);

/// <summary>Encodes and incrementally reads FE DC BA | flags | opcode | big-endian body length | body | EF frames.</summary>
public static class FrameCodec
{
    /// <summary>Maximum accepted body length, in bytes.</summary>
    public const int MaximumBodyLength = 512;

    /// <summary>Encode one frame. Hardware compatibility is unverified.</summary>
    public static byte[] Encode(Frame frame)
    {
        ArgumentNullException.ThrowIfNull(frame);
        ArgumentNullException.ThrowIfNull(frame.Body);
        if (frame.Body.Length > MaximumBodyLength) throw new ArgumentOutOfRangeException(nameof(frame));
        byte[] result = new byte[frame.Body.Length + 8];
        result[0] = 0xfe; result[1] = 0xdc; result[2] = 0xba;
        result[3] = frame.Flags; result[4] = frame.Opcode;
        result[5] = (byte)(frame.Body.Length >> 8); result[6] = (byte)frame.Body.Length;
        frame.Body.CopyTo(result, 7); result[^1] = 0xef;
        return result;
    }

    /// <summary>Consumes garbage and one complete frame; retains any incomplete candidate for the next read.</summary>
    public static bool TryRead(ref ReadOnlySequence<byte> buffer, out Frame? frame)
    {
        frame = null;
        while (buffer.Length >= 3)
        {
            var reader = new SequenceReader<byte>(buffer);
            reader.TryRead(out var a); reader.TryRead(out var b); reader.TryRead(out var c);
            if (a != 0xfe || b != 0xdc || c != 0xba) { buffer = buffer.Slice(1); continue; }
            if (buffer.Length < 7) return false;
            reader.TryRead(out byte flags); reader.TryRead(out byte opcode);
            reader.TryRead(out byte high); reader.TryRead(out byte low);
            int length = (high << 8) | low;
            if (length > MaximumBodyLength) { buffer = buffer.Slice(1); continue; }
            int total = length + 8;
            if (buffer.Length < total) return false;
            var body = buffer.Slice(7, length).ToArray();
            var end = new SequenceReader<byte>(buffer.Slice(7 + length));
            end.TryRead(out byte terminator);
            if (terminator != 0xef) { buffer = buffer.Slice(1); continue; }
            frame = new Frame(flags, opcode, body);
            buffer = buffer.Slice(total);
            return true;
        }
        return false;
    }
}

/// <summary>Provides nonzero byte sequence numbers, wrapping after 255.</summary>
public sealed class SequenceNumbers
{
    private byte current;
    /// <summary>Returns the next nonzero sequence number.</summary>
    public byte Next() { current = current == byte.MaxValue ? (byte)1 : (byte)(current + 1); return current; }
}
