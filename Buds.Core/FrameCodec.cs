using System.Buffers;

namespace Buds.Core;

/// <summary>A frame containing the flags, opcode and opaque body of an RCSP message.</summary>
public sealed record Frame(byte Flags, byte Opcode, byte[] Body);

/// <summary>Encodes and incrementally reads FE DC BA | flags | opcode | big-endian body length | body | EF frames.</summary>
public static class FrameCodec
{
    public const byte Preamble0 = 0xfe;
    public const byte Preamble1 = 0xdc;
    public const byte Preamble2 = 0xba;
    public const byte Terminator = 0xef;

    /// <summary>Frame overhead in bytes: 3-byte preamble + flags + opcode + 2-byte length + terminator.</summary>
    public const int OverheadBytes = 8;

    /// <summary>Maximum accepted body length, in bytes.</summary>
    public const int MaximumBodyLength = 512;

    /// <summary>Encode one frame into a freshly allocated byte array. Hardware compatibility varies by model.</summary>
    public static byte[] Encode(Frame frame)
    {
        ArgumentNullException.ThrowIfNull(frame);
        ArgumentNullException.ThrowIfNull(frame.Body);
        if (frame.Body.Length > MaximumBodyLength)
            throw new ArgumentOutOfRangeException(nameof(frame), $"Body length {frame.Body.Length} exceeds {MaximumBodyLength} bytes.");

        byte[] result = new byte[frame.Body.Length + OverheadBytes];
        result[0] = Preamble0;
        result[1] = Preamble1;
        result[2] = Preamble2;
        result[3] = frame.Flags;
        result[4] = frame.Opcode;
        result[5] = (byte)(frame.Body.Length >> 8);
        result[6] = (byte)frame.Body.Length;
        frame.Body.CopyTo(result, 7);
        result[^1] = Terminator;
        return result;
    }

    /// <summary>
    /// Fast-scans past garbage bytes and consumes one complete frame; retains any incomplete candidate for the next read.
    /// </summary>
    public static bool TryRead(ref ReadOnlySequence<byte> buffer, out Frame? frame)
    {
        frame = null;
        while (buffer.Length >= 3)
        {
            var reader = new SequenceReader<byte>(buffer);
            if (!reader.TryAdvanceTo(Preamble0, advancePastDelimiter: false))
            {
                // No preamble start byte anywhere in the buffer; discard everything.
                buffer = buffer.Slice(buffer.End);
                return false;
            }

            if (reader.Consumed > 0)
            {
                buffer = buffer.Slice(reader.Position);
                if (buffer.Length < 3) return false;
            }

            reader.Advance(1); // Past Preamble0 (0xFE)
            if (!reader.TryRead(out byte b) || !reader.TryRead(out byte c) || b != Preamble1 || c != Preamble2)
            {
                buffer = buffer.Slice(1);
                continue;
            }

            if (buffer.Length < 7) return false;

            reader.TryRead(out byte flags);
            reader.TryRead(out byte opcode);
            reader.TryRead(out byte high);
            reader.TryRead(out byte low);

            int length = (high << 8) | low;
            if (length > MaximumBodyLength)
            {
                buffer = buffer.Slice(1);
                continue;
            }

            int total = length + OverheadBytes;
            if (buffer.Length < total) return false;

            // Validate terminator before allocating the body array.
            var terminatorReader = reader;
            terminatorReader.Advance(length);
            if (!terminatorReader.TryRead(out byte terminator) || terminator != Terminator)
            {
                buffer = buffer.Slice(1);
                continue;
            }

            byte[] body = length == 0 ? [] : buffer.Slice(7, length).ToArray();
            frame = new Frame(flags, opcode, body);
            buffer = buffer.Slice(total);
            return true;
        }
        return false;
    }
}

/// <summary>Provides nonzero byte sequence numbers, wrapping from 255 back to 1.</summary>
public sealed class SequenceNumbers
{
    private byte current;

    /// <summary>Returns the next nonzero sequence number.</summary>
    public byte Next()
    {
        current = current == byte.MaxValue ? (byte)1 : (byte)(current + 1);
        return current;
    }
}
