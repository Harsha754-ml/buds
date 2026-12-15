using System.Buffers;
using Buds.Core;
using Windows.Devices.Bluetooth;
using Windows.Devices.Bluetooth.Rfcomm;
using Windows.Networking.Sockets;
using Windows.Storage.Streams;

namespace Buds;

// UNVERIFIED on Redmi Buds 4 Active. Read-only probe; releases the single-client channel promptly.
internal static class DeviceSnapshot
{
    internal static async Task<string> ReadAsync(string deviceId, CancellationToken cancellationToken)
    {
        using var device = await BluetoothDevice.FromIdAsync(deviceId).AsTask(cancellationToken);
        if (device == null) return "Device is no longer available.";
        RfcommDeviceService? service = null;
        foreach (var uuid in new[] { new Guid("0000fd2d-0000-1000-8000-00805f9b34fb"), new Guid("00001101-0000-1000-8000-00805f9b34fb") })
        {
            var result = await device.GetRfcommServicesForIdAsync(RfcommServiceId.FromUuid(uuid), BluetoothCacheMode.Uncached).AsTask(cancellationToken);
            if (result.Services.Count == 0) continue;
            service = result.Services[0];
            foreach (var other in result.Services.Skip(1)) other.Dispose();
            break;
        }
        if (service == null) return "No supported control channel found; Windows battery remains available.";
        using (service)
        using (var socket = new StreamSocket())
        {
            socket.Control.NoDelay = true;
            await socket.ConnectAsync(service.ConnectionHostName, service.ConnectionServiceName).AsTask(cancellationToken);
            using var writer = new DataWriter(socket.OutputStream);
            using var reader = new DataReader(socket.InputStream) { InputStreamOptions = InputStreamOptions.Partial };
            var bytes = FrameCodec.Encode(new Frame(0xc0, 0x02, new byte[] { 1, 255, 255, 255, 255 }));
            writer.WriteBytes(bytes);
            await writer.StoreAsync().AsTask(cancellationToken);
            var pending = new List<byte>();
            while (pending.Count < 4096)
            {
                uint count = await reader.LoadAsync(512).AsTask(cancellationToken);
                if (count == 0) break;
                var chunk = new byte[count]; reader.ReadBytes(chunk); pending.AddRange(chunk);
                var buffer = new ReadOnlySequence<byte>(pending.ToArray());
                while (FrameCodec.TryRead(ref buffer, out var frame))
                {
                    if (frame is null) continue;
                    if (frame.Opcode is 0x0e or 0xf4 && (frame.Flags & 0x80) != 0 && frame.Body.Length > 0)
                    {
                        writer.WriteBytes(FrameCodec.Encode(new Frame(0, frame.Opcode, new byte[] { 0, frame.Body[0] })));
                        await writer.StoreAsync().AsTask(cancellationToken);
                    }
                    if (frame.Opcode != 0x02 || (frame.Flags & 0x80) != 0 || frame.Body.Length < 2 || frame.Body[1] != 1) continue;
                    if (frame.Body[0] != 0) return "The earbuds rejected the device information request.";
                    if (!Attributes.TryParse(frame.Body.AsSpan(2), out var fields)) return "The earbuds returned an unrecognized response.";
                    if (!fields.TryGetValue(7, out var battery) || battery.Length < 3) return "Control channel responded; separate battery levels were not reported.";
                    static string Format(byte value) { var b = Attributes.DecodeBattery(value); return b.Percent is int p ? $"{p}%{(b.Charging ? " charging" : "")}" : "—"; }
                    return $"Left {Format(battery[0])}   ·   Right {Format(battery[1])}   ·   Case {Format(battery[2])}";
                }
                pending = buffer.ToArray().ToList();
            }
            return "No complete response from the earbuds.";
        }
    }
}
