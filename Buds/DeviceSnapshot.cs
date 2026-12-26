using System.Buffers;
using System.Collections.Concurrent;
using System.Diagnostics;
using Buds.Core;
using Windows.Devices.Bluetooth;
using Windows.Devices.Bluetooth.Rfcomm;
using Windows.Networking.Sockets;
using Windows.Storage.Streams;

namespace Buds;

internal sealed record ProbeResult(
    ProbeStage Stage,
    string Message,
    SplitBatteryReport? SplitBattery = null,
    string? Protocol = null);

/// <summary>
/// Read-only multi-channel split-battery probe.
/// Strictly gates RCSP frames so they are never sent to arbitrary generic SPP devices unless explicitly overridden.
/// </summary>
internal static class DeviceSnapshot
{
    private const int MaxBufferedBytes = 8192;
    private static readonly ConcurrentDictionary<string, Guid> CachedWorkingUuid = new();

    internal static async Task<ProbeResult> ReadAsync(
        string deviceId,
        bool explicitLabOverride,
        CancellationToken cancellationToken)
    {
        using var device = await BluetoothDevice.FromIdAsync(deviceId).AsTask(cancellationToken);
        if (device == null)
            return new ProbeResult(ProbeStage.Unsupported, "Device is no longer available.");

        // Read BLE Battery Service (0x180F / 0x2A19) first as a safe standard check.
        var gatt = await WindowsBattery.ReadBleGattBatteryAsync(device.BluetoothAddress, cancellationToken);

        // Query advertised RFCOMM RCSP UUID safely.
        var foundUuids = new List<Guid>();
        RfcommDeviceService? service = null;
        Guid selectedUuid = Guid.Empty;

        try
        {
            var rcspResult = await device
                .GetRfcommServicesForIdAsync(RfcommServiceId.FromUuid(CompatibilityRegistry.RcspServiceUuid), BluetoothCacheMode.Uncached)
                .AsTask(cancellationToken);
            if (rcspResult.Services.Count > 0)
            {
                foundUuids.Add(CompatibilityRegistry.RcspServiceUuid);
                service = rcspResult.Services[0];
                selectedUuid = CompatibilityRegistry.RcspServiceUuid;
                foreach (var other in rcspResult.Services.Skip(1)) other.Dispose();
            }
        }
        catch (OperationCanceledException) { throw; }
        catch (Exception ex) { Debug.WriteLine($"RCSP UUID lookup unavailable: {ex.Message}"); }

        bool canProbeRcsp = CompatibilityRegistry.CanProbeRcsp(device.Name, foundUuids, explicitLabOverride);

        if (service == null && explicitLabOverride && canProbeRcsp)
        {
            try
            {
                var sppResult = await device
                    .GetRfcommServicesForIdAsync(RfcommServiceId.FromUuid(CompatibilityRegistry.SppServiceUuid), BluetoothCacheMode.Uncached)
                    .AsTask(cancellationToken);
                if (sppResult.Services.Count > 0)
                {
                    service = sppResult.Services[0];
                    selectedUuid = CompatibilityRegistry.SppServiceUuid;
                    foreach (var other in sppResult.Services.Skip(1)) other.Dispose();
                }
            }
            catch (OperationCanceledException) { throw; }
            catch (Exception ex) { Debug.WriteLine($"SPP lookup unavailable: {ex.Message}"); }
        }

        if (service == null)
        {
            if (gatt != null)
                return new ProbeResult(ProbeStage.Completed, $"BLE Battery Service reported {gatt.Percent}%.", Protocol: gatt.Source);
            return new ProbeResult(ProbeStage.Unsupported, "No verified split-battery control channel found. Standard Windows/HFP battery remains active.");
        }

        if (!canProbeRcsp)
        {
            service.Dispose();
            if (gatt != null)
                return new ProbeResult(ProbeStage.Completed, $"BLE Battery Service reported {gatt.Percent}% (RCSP skipped: not verified).", Protocol: gatt.Source);
            return new ProbeResult(ProbeStage.Unsupported, "RCSP skipped: device is not verified for RCSP.");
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
                            return new ProbeResult(ProbeStage.Completed, report.FormatSummary(), report, "RFCOMM RCSP");
                        return new ProbeResult(ProbeStage.Unsupported, error ?? "Control channel responded without split battery fields.", Protocol: "RFCOMM");
                    }
                }

                int unread = (int)buffer.Length;
                if (unread > 0 && unread < buffered)
                    buffer.CopyTo(scratch.AsSpan(0, unread));
                buffered = unread;
            }

            if (gatt != null)
                return new ProbeResult(ProbeStage.Completed, $"BLE Battery Service reported {gatt.Percent}% (no RCSP response).", Protocol: gatt.Source);

            return new ProbeResult(ProbeStage.TimedOut, "No split-battery response from this device.");
        }
    }
}
