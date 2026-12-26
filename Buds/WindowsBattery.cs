using System.Collections.Concurrent;
using System.Diagnostics;
using System.Globalization;
using System.Runtime.InteropServices;
using Buds.Core;
using Microsoft.Win32;
using Windows.Devices.Bluetooth;
using Windows.Devices.Bluetooth.GenericAttributeProfile;
using Windows.Storage.Streams;

namespace Buds;

internal sealed record BatteryLookupResult(int Percent, string Source);

/// <summary>
/// Universal multi-layer battery reader for Windows:
/// 1. DEVPKEY_Bluetooth_Battery across BTHENUM (HFP 111e prioritized, then any matching service node) and BTHLE.
/// 2. BLE GATT Battery Service (0x180F / 0x2A19) fallback when available.
/// </summary>
internal static class WindowsBattery
{
    private static readonly PropertyKey BluetoothBatteryKey = new()
    {
        Format = new Guid("104EA319-6EE2-4701-BD47-8DDBF425BBE5"),
        Id = 2
    };

    private static readonly ConcurrentDictionary<ulong, string[]> CachedInstancePaths = new();

    [StructLayout(LayoutKind.Sequential)]
    private struct PropertyKey { public Guid Format; public uint Id; }

    [DllImport("cfgmgr32.dll", CharSet = CharSet.Unicode)]
    private static extern int CM_Locate_DevNodeW(out uint node, string id, uint flags);

    [DllImport("cfgmgr32.dll", CharSet = CharSet.Unicode)]
    private static extern int CM_Get_DevNode_PropertyW(uint node, ref PropertyKey key, out uint type, byte[] data, ref uint size, uint flags);

    /// <summary>Reads the best available Bluetooth battery level across HFP and generic Classic/LE devnodes.</summary>
    internal static BatteryLookupResult? ReadHandsFreeLevel(ulong address)
    {
        var paths = CachedInstancePaths.GetOrAdd(address, FindMatchingInstancePaths);
        var result = ReadFromPaths(paths);
        if (result != null) return result;

        // If cached paths became stale (e.g., device re-paired), rescan once.
        var refreshed = FindMatchingInstancePaths(address);
        CachedInstancePaths[address] = refreshed;
        return ReadFromPaths(refreshed);
    }

    internal static void ClearCache() => CachedInstancePaths.Clear();

    private static BatteryLookupResult? ReadFromPaths(string[] paths)
    {
        byte[] data = new byte[4];
        foreach (string instancePath in paths)
        {
            if (CM_Locate_DevNodeW(out uint node, instancePath, 0) != 0) continue;
            var key = BluetoothBatteryKey;
            uint size = (uint)data.Length;
            if (CM_Get_DevNode_PropertyW(node, ref key, out uint type, data, ref size, 0) != 0) continue;

            int value = type switch
            {
                3 when size >= 1 => data[0],
                6 or 7 when size >= 4 => BitConverter.ToInt32(data, 0),
                _ => -1
            };

            if (value is >= 0 and <= 100)
            {
                string source = instancePath.Contains("111e", StringComparison.OrdinalIgnoreCase)
                    ? "Windows HFP"
                    : instancePath.StartsWith("BTHLE", StringComparison.OrdinalIgnoreCase)
                        ? "Bluetooth LE"
                        : "Bluetooth device node";
                return new BatteryLookupResult(value, source);
            }
        }
        return null;
    }

    private static string[] FindMatchingInstancePaths(ulong address)
    {
        string match = address.ToString("X12", CultureInfo.InvariantCulture);
        var hfp = new List<string>();
        var other = new List<string>();

        ScanEnumRoot(@"SYSTEM\CurrentControlSet\Enum\BTHENUM", "BTHENUM", match, hfp, other);
        ScanEnumRoot(@"SYSTEM\CurrentControlSet\Enum\BTHLE", "BTHLE", match, hfp, other);
        ScanEnumRoot(@"SYSTEM\CurrentControlSet\Enum\BTHLEDEVICE", "BTHLEDEVICE", match, hfp, other);

        hfp.AddRange(other);
        return hfp.ToArray();
    }

    private static void ScanEnumRoot(string registryPath, string prefix, string addressHex, List<string> hfp, List<string> other)
    {
        try
        {
            using var root = Registry.LocalMachine.OpenSubKey(registryPath);
            if (root == null) return;
            foreach (string service in root.GetSubKeyNames())
            {
                bool isHfp = service.Contains("111e", StringComparison.OrdinalIgnoreCase);
                using var entries = root.OpenSubKey(service);
                if (entries == null) continue;
                foreach (string entry in entries.GetSubKeyNames())
                {
                    if (!entry.Contains(addressHex, StringComparison.OrdinalIgnoreCase)) continue;
                    string path = $@"{prefix}\{service}\{entry}";
                    if (isHfp) hfp.Add(path);
                    else other.Add(path);
                }
            }
        }
        catch (Exception ex)
        {
            Debug.WriteLine($"Registry scan skipped for {prefix}: {ex.Message}");
        }
    }

    /// <summary>Reads standard BLE GATT Battery Service (0x180F / 0x2A19) if exposed by the device.</summary>
    internal static async Task<BatteryLookupResult?> ReadBleGattBatteryAsync(ulong address, CancellationToken cancellationToken)
    {
        try
        {
            using var leDevice = await BluetoothLEDevice.FromBluetoothAddressAsync(address).AsTask(cancellationToken);
            if (leDevice == null) return null;

            var servicesResult = await leDevice
                .GetGattServicesForUuidAsync(RcspProtocol.BleBatteryServiceUuid, BluetoothCacheMode.Uncached)
                .AsTask(cancellationToken);

            if (servicesResult.Status != GattCommunicationStatus.Success || servicesResult.Services.Count == 0)
                return null;

            using var service = servicesResult.Services[0];
            foreach (var extra in servicesResult.Services.Skip(1)) extra.Dispose();

            var charResult = await service
                .GetCharacteristicsForUuidAsync(RcspProtocol.BleBatteryLevelCharacteristicUuid, BluetoothCacheMode.Uncached)
                .AsTask(cancellationToken);

            if (charResult.Status != GattCommunicationStatus.Success || charResult.Characteristics.Count == 0)
                return null;

            var readResult = await charResult.Characteristics[0]
                .ReadValueAsync(BluetoothCacheMode.Uncached)
                .AsTask(cancellationToken);

            if (readResult.Status != GattCommunicationStatus.Success || readResult.Value == null || readResult.Value.Length == 0)
                return null;

            using var reader = DataReader.FromBuffer(readResult.Value);
            byte level = reader.ReadByte();
            if (level <= 100)
                return new BatteryLookupResult(level, "BLE GATT (0x180F)");
        }
        catch (OperationCanceledException)
        {
            throw;
        }
        catch (Exception ex)
        {
            Debug.WriteLine($"BLE GATT battery read unavailable: {ex.Message}");
        }
        return null;
    }
}
