using System.Buffers;
using System.Collections.Concurrent;
using System.Diagnostics;
using Buds.Core;
using Windows.Devices.Bluetooth;
using Windows.Devices.Bluetooth.Rfcomm;
using Windows.Networking.Sockets;
using Windows.Storage.Streams;

namespace Buds;

internal sealed record ProbeResult(string Message, SplitBatteryReport? SplitBattery = null, string? Protocol = null);

/// <summary>
/// Read-only multi-channel split-battery probe.
/// Tries Xiaomi/Redmi RCSP and standard SPP RFCOMM UUIDs, then falls back cleanly.
/// </summary>
internal static class DeviceSnapshot
{
    private const int MaxBufferedBytes = 8192;
    private static readonly ConcurrentDictionary<string, Guid> CachedWorkingUuid = new();

    internal static async Task<ProbeResult> ReadAsync(string deviceId, CancellationToken cancellationToken)
    {
        using var device = await BluetoothDevice.FromIdAsync(deviceId).AsTask(cancellationToken);
        if (device == null) return new ProbeResult("Device is no longer available.");

        var candidateUuids = GetPrioritizedUuids(deviceId);
        RfcommDeviceService? service = null;
        Guid selectedUuid = Guid.Empty;

        foreach (var uuid in candidateUuids)
        {
            cancellationToken.ThrowIfCancellationRequested();
            try
            {
                var result = await device
                    .GetRfcommServicesForIdAsync(RfcommServiceId.FromUuid(uuid), BluetoothCacheMode.Uncached)
                    .AsTask(cancellationToken);

                if (result.Services.Count == 0) continue;
                service = result.Services[0];
                selectedUuid = uuid;
                foreach (var other in result.Services.Skip(1)) other.Dispose();
                break;
            }
            catch (OperationCanceledException) { throw; }
            catch (Exception ex)
            {
                Debug.WriteLine($"RFCOMM UUID {uuid} unavailable: {ex.Message}");
            }
        }

        if (service == null)
        {
            var gatt = await WindowsBattery.ReadBleGattBatteryAsync(device.BluetoothAddress, cancellationToken);
            if (gatt != null)
                return new ProbeResult($"BLE GATT reported {gatt.Percent}% (no split RCSP channel).", Protocol: gatt.Source);

            return new ProbeResult("No split-battery control channel found. Standard Windows/HFP battery remains active.");
        }

        using (service)
        using (var socket = new StreamSocket())
        {
            socket.Control.NoDelay = true;
            await socket.ConnectAsync(service.ConnectionHostName, service.ConnectionServiceName).AsTask(cancellationToken);

            using var writer = new DataWriter(socket.OutputStream);
            using var reader = new DataReader(socket.InputStream) { InputStreamOptions = InputStreamOptions.Partial };

            var sequence = new SequenceNumbers();
            byte reqSeq = sequence.Next();
            writer.WriteBytes(FrameCodec.Encode(RcspProtocol.CreateDeviceInfoRequest(reqSeq)));
            await writer.StoreAsync().AsTask(cancellationToken);

            byte[] scratch = new byte[MaxBufferedBytes];
            int buffered = 0;

            while (buffered < MaxBufferedBytes)
            {
                uint remaining = (uint)Math.Min(512, MaxBufferedBytes - buffered);
                uint count = await reader.LoadAsync(remaining).AsTask(cancellationToken);
                if (count == 0) break;

                byte[] chunk = new byte[count];
                reader.ReadBytes(chunk);
                System.Buffer.BlockCopy(chunk, 0, scratch, buffered, (int)count);
                buffered += (int)count;

                var buffer = new ReadOnlySequence<byte>(scratch, 0, buffered);
                while (FrameCodec.TryRead(ref buffer, out var frame))
                {
                    if (frame is null) continue;

                    if (RcspProtocol.TryCreateNotificationAck(frame, out var ack) && ack != null)
                    {
                        writer.WriteBytes(FrameCodec.Encode(ack));
                        await writer.StoreAsync().AsTask(cancellationToken);
                    }

                    if (RcspProtocol.TryParseDeviceInfoBattery(frame, reqSeq, out var report, out var error))
                    {
                        CachedWorkingUuid[deviceId] = selectedUuid;
                        if (report != null)
                            return new ProbeResult(report.FormatSummary(), report, "RFCOMM RCSP");
                        return new ProbeResult(error ?? "Control channel responded without split battery fields.", Protocol: "RFCOMM");
                    }
                }

                // Compact remaining unread bytes to the start of the scratch buffer.
                int unread = (int)buffer.Length;
                if (unread > 0 && unread < buffered)
                {
                    buffer.CopyTo(scratch.AsSpan(0, unread));
                }
                buffered = unread;
            }

            return new ProbeResult("No split-battery response from this device (standard battery remains active).");
        }
    }

    private static IEnumerable<Guid> GetPrioritizedUuids(string deviceId)
    {
        if (CachedWorkingUuid.TryGetValue(deviceId, out var preferred))
            return new[] { preferred }.Concat(RcspProtocol.CandidateRfcommUuids.Where(u => u != preferred));
        return RcspProtocol.CandidateRfcommUuids;
    }
}
