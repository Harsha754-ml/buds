using System.Runtime.InteropServices;

namespace Buds;

internal sealed record AudioStatus(float Volume, bool Muted, string OutputName);

/// <summary>
/// Cached CoreAudio endpoint controller for the default Windows render device.
/// Avoids creating/releasing COM objects on every slider drag tick and exposes mute + friendly device name.
/// </summary>
internal static class AudioVolume
{
    private static readonly object Gate = new();
    private static IMMDeviceEnumerator? cachedEnumerator;
    private static IMMDevice? cachedDevice;
    private static IAudioEndpointVolume? cachedEndpoint;
    private static string? cachedDeviceId;

    private static readonly PropertyKey FriendlyNameKey = new()
    {
        FmtId = new Guid("A45C254E-DF1C-4EFD-8020-67D146A850E0"),
        Pid = 14
    };

    public static AudioStatus GetStatus()
    {
        lock (Gate)
        {
            try
            {
                var (endpoint, name) = EnsureEndpointLocked();
                Marshal.ThrowExceptionForHR(endpoint.GetMasterVolumeLevelScalar(out float value));
                Marshal.ThrowExceptionForHR(endpoint.GetMute(out bool muted));
                return new AudioStatus(value, muted, name);
            }
            catch
            {
                ResetLocked();
                var (endpoint, name) = EnsureEndpointLocked();
                Marshal.ThrowExceptionForHR(endpoint.GetMasterVolumeLevelScalar(out float value));
                Marshal.ThrowExceptionForHR(endpoint.GetMute(out bool muted));
                return new AudioStatus(value, muted, name);
            }
        }
    }

    public static void Set(float value)
    {
        float clamped = Math.Clamp(value, 0f, 1f);
        lock (Gate)
        {
            try
            {
                var (endpoint, _) = EnsureEndpointLocked();
                var context = Guid.Empty;
                Marshal.ThrowExceptionForHR(endpoint.SetMasterVolumeLevelScalar(clamped, ref context));
            }
            catch
            {
                ResetLocked();
                var (endpoint, _) = EnsureEndpointLocked();
                var context = Guid.Empty;
                Marshal.ThrowExceptionForHR(endpoint.SetMasterVolumeLevelScalar(clamped, ref context));
            }
        }
    }

    public static void SetMute(bool muted)
    {
        lock (Gate)
        {
            try
            {
                var (endpoint, _) = EnsureEndpointLocked();
                var context = Guid.Empty;
                Marshal.ThrowExceptionForHR(endpoint.SetMute(muted, ref context));
            }
            catch
            {
                ResetLocked();
                var (endpoint, _) = EnsureEndpointLocked();
                var context = Guid.Empty;
                Marshal.ThrowExceptionForHR(endpoint.SetMute(muted, ref context));
            }
        }
    }

    public static void Release()
    {
        lock (Gate) ResetLocked();
    }

    private static (IAudioEndpointVolume Endpoint, string Name) EnsureEndpointLocked()
    {
        cachedEnumerator ??= (IMMDeviceEnumerator)new MMDeviceEnumerator();
        Marshal.ThrowExceptionForHR(cachedEnumerator.GetDefaultAudioEndpoint(0, 1, out var current));

        string? currentId = null;
        try { current.GetId(out currentId); } catch { }

        if (cachedEndpoint != null && cachedDeviceId != null && currentId == cachedDeviceId)
        {
            Marshal.ReleaseComObject(current);
            return (cachedEndpoint, ReadFriendlyName(cachedDevice!));
        }

        // Default output changed — swap cached endpoint.
        if (cachedEndpoint != null) Marshal.ReleaseComObject(cachedEndpoint);
        if (cachedDevice != null) Marshal.ReleaseComObject(cachedDevice);

        cachedDevice = current;
        cachedDeviceId = currentId;

        var iid = typeof(IAudioEndpointVolume).GUID;
        Marshal.ThrowExceptionForHR(cachedDevice.Activate(ref iid, 23, IntPtr.Zero, out object instance));
        cachedEndpoint = (IAudioEndpointVolume)instance;
        return (cachedEndpoint, ReadFriendlyName(cachedDevice));
    }

    private static string ReadFriendlyName(IMMDevice device)
    {
        IPropertyStore? store = null;
        try
        {
            if (device.OpenPropertyStore(0, out store) != 0 || store == null)
                return "Default Windows output";

            var key = FriendlyNameKey;
            if (store.GetValue(ref key, out var prop) != 0)
                return "Default Windows output";

            try
            {
                if (prop.vt == 31 && prop.pwszVal != IntPtr.Zero) // VT_LPWSTR
                {
                    string? name = Marshal.PtrToStringUni(prop.pwszVal);
                    if (!string.IsNullOrWhiteSpace(name)) return name;
                }
            }
            finally
            {
                PropVariantClear(ref prop);
            }
        }
        catch { }
        finally
        {
            if (store != null) Marshal.ReleaseComObject(store);
        }
        return "Default Windows output";
    }

    private static void ResetLocked()
    {
        if (cachedEndpoint != null) { Marshal.ReleaseComObject(cachedEndpoint); cachedEndpoint = null; }
        if (cachedDevice != null) { Marshal.ReleaseComObject(cachedDevice); cachedDevice = null; }
        if (cachedEnumerator != null) { Marshal.ReleaseComObject(cachedEnumerator); cachedEnumerator = null; }
        cachedDeviceId = null;
    }

    [DllImport("ole32.dll")]
    private static extern int PropVariantClear(ref PropVariant pvar);

    [StructLayout(LayoutKind.Sequential)]
    private struct PropertyKey { public Guid FmtId; public uint Pid; }

    [StructLayout(LayoutKind.Explicit)]
    private struct PropVariant
    {
        [FieldOffset(0)] public ushort vt;
        [FieldOffset(8)] public IntPtr pwszVal;
    }

    [ComImport, Guid("BCDE0395-E52F-467C-8E3D-C4579291692E")]
    private class MMDeviceEnumerator { }

    [ComImport, Guid("A95664D2-9614-4F35-A746-DE8DB63617E6"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IMMDeviceEnumerator
    {
        [PreserveSig] int EnumAudioEndpoints(int flow, int state, out IntPtr devices);
        [PreserveSig] int GetDefaultAudioEndpoint(int flow, int role, out IMMDevice device);
    }

    [ComImport, Guid("D666063F-1587-4E43-81F1-B948E807363F"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IMMDevice
    {
        [PreserveSig] int Activate(ref Guid iid, int clsCtx, IntPtr activationParams, [MarshalAs(UnmanagedType.IUnknown)] out object instance);
        [PreserveSig] int OpenPropertyStore(int stgmAccess, out IPropertyStore properties);
        [PreserveSig] int GetId([MarshalAs(UnmanagedType.LPWStr)] out string id);
    }

    [ComImport, Guid("886D8EEB-8CF2-4446-8D02-CDBA1DBDCF99"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IPropertyStore
    {
        [PreserveSig] int GetCount(out uint cProps);
        [PreserveSig] int GetAt(uint iProp, out PropertyKey pkey);
        [PreserveSig] int GetValue(ref PropertyKey key, out PropVariant pv);
    }

    [ComImport, Guid("5CDF2C82-841E-4546-9722-0CF74078229A"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IAudioEndpointVolume
    {
        [PreserveSig] int RegisterControlChangeNotify(IntPtr notify);
        [PreserveSig] int UnregisterControlChangeNotify(IntPtr notify);
        [PreserveSig] int GetChannelCount(out uint count);
        [PreserveSig] int SetMasterVolumeLevel(float level, ref Guid context);
        [PreserveSig] int SetMasterVolumeLevelScalar(float level, ref Guid context);
        [PreserveSig] int GetMasterVolumeLevel(out float level);
        [PreserveSig] int GetMasterVolumeLevelScalar(out float level);
        [PreserveSig] int SetChannelVolumeLevel(uint channel, float level, ref Guid context);
        [PreserveSig] int SetChannelVolumeLevelScalar(uint channel, float level, ref Guid context);
        [PreserveSig] int GetChannelVolumeLevel(uint channel, out float level);
        [PreserveSig] int GetChannelVolumeLevelScalar(uint channel, out float level);
        [PreserveSig] int SetMute([MarshalAs(UnmanagedType.Bool)] bool mute, ref Guid context);
        [PreserveSig] int GetMute([MarshalAs(UnmanagedType.Bool)] out bool mute);
    }
}
