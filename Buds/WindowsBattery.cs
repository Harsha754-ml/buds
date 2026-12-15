using System.Globalization;
using System.Runtime.InteropServices;
using Microsoft.Win32;

namespace Buds;

// UNVERIFIED on Redmi Buds 4 Active. Windows' HFP driver may expose a single aggregate level.
internal static class WindowsBattery
{
    [StructLayout(LayoutKind.Sequential)]
    private struct PropertyKey { public Guid Format; public uint Id; }
    [DllImport("cfgmgr32.dll", CharSet = CharSet.Unicode)]
    private static extern int CM_Locate_DevNodeW(out uint node, string id, uint flags);
    [DllImport("cfgmgr32.dll", CharSet = CharSet.Unicode)]
    private static extern int CM_Get_DevNode_PropertyW(uint node, ref PropertyKey key, out uint type, byte[] data, ref uint size, uint flags);

    internal static int? ReadHandsFreeLevel(ulong address)
    {
        string match = address.ToString("X12", CultureInfo.InvariantCulture);
        using var root = Registry.LocalMachine.OpenSubKey(@"SYSTEM\CurrentControlSet\Enum\BTHENUM");
        if (root == null) return null;
        foreach (string service in root.GetSubKeyNames())
        {
            if (!service.Contains("111e", StringComparison.OrdinalIgnoreCase)) continue;
            using var entries = root.OpenSubKey(service);
            if (entries == null) continue;
            foreach (string entry in entries.GetSubKeyNames())
            {
                if (!entry.Contains(match, StringComparison.OrdinalIgnoreCase)) continue;
                if (CM_Locate_DevNodeW(out uint node, $@"BTHENUM\{service}\{entry}", 0) != 0) continue;
                var key = new PropertyKey { Format = new Guid("104EA319-6EE2-4701-BD47-8DDBF425BBE5"), Id = 2 };
                byte[] data = new byte[4]; uint size = (uint)data.Length;
                if (CM_Get_DevNode_PropertyW(node, ref key, out uint type, data, ref size, 0) != 0) continue;
                int value = type switch { 3 when size >= 1 => data[0], 6 or 7 when size >= 4 => BitConverter.ToInt32(data), _ => -1 };
                if (value is >= 0 and <= 100) return value;
            }
        }
        return null;
    }
}
