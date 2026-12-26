using System.ComponentModel;
using System.Runtime.CompilerServices;
using System.Windows.Media.Imaging;
using Buds.Core;
using Windows.Devices.Enumeration;

namespace Buds.ViewModels;

internal sealed record DeviceChoice(DeviceInformation Info, bool Connected, string Brand, CompatibilityEntry Compatibility)
{
    public string Label => $"{Info.Name}  ·  {(Connected ? "Connected" : "Paired")}";
}

/// <summary>
/// Presentation state for the Windows WPF companion (MVVM).
/// Keeps UI thread decoupled from Bluetooth and CoreAudio calls.
/// </summary>
internal sealed class MainViewModel : INotifyPropertyChanged
{
    private string deviceName = "Looking for devices…";
    private string deviceStatus = "Checking paired Bluetooth audio devices";
    private string brandLabel = "Universal Audio";
    private string compatibilityText = "Protocol verified (OS standard)";
    private string batteryText = "—";
    private string batteryDetail = "Connect a device to read battery status.";
    private string lastUpdatedText = "";
    private string probeStatus = "Read-only diagnostics ready.";
    private string volumeText = "—";
    private string outputName = "Default Windows output";
    private string muteLabel = "Mute";
    private string leftBattery = "—";
    private string rightBattery = "—";
    private string caseBattery = "—";
    private double batteryPercentValue;
    private double volumeValue;
    private bool isConnected;
    private bool hasSplitBattery;
    private bool isLowBattery;
    private bool isMuted;
    private bool isVolumeEnabled;
    private bool isProbing;
    private bool showAllDevices;
    private bool allowExperimentalRcsp;
    private BitmapImage? deviceThumbnail;
    private string updateStatus = "Checks GitHub Releases only when clicked.";
    private string? updateReleaseUrl;

    public string DeviceName { get => deviceName; set => SetField(ref deviceName, value); }
    public string DeviceStatus { get => deviceStatus; set => SetField(ref deviceStatus, value); }
    public string BrandLabel { get => brandLabel; set => SetField(ref brandLabel, value); }
    public string CompatibilityText { get => compatibilityText; set => SetField(ref compatibilityText, value); }
    public string BatteryText { get => batteryText; set => SetField(ref batteryText, value); }
    public string BatteryDetail { get => batteryDetail; set => SetField(ref batteryDetail, value); }
    public string LastUpdatedText { get => lastUpdatedText; set => SetField(ref lastUpdatedText, value); }
    public string ProbeStatus { get => probeStatus; set => SetField(ref probeStatus, value); }
    public string VolumeText { get => volumeText; set => SetField(ref volumeText, value); }
    public string OutputName { get => outputName; set => SetField(ref outputName, value); }
    public string MuteLabel { get => muteLabel; set => SetField(ref muteLabel, value); }
    public string LeftBattery { get => leftBattery; set => SetField(ref leftBattery, value); }
    public string RightBattery { get => rightBattery; set => SetField(ref rightBattery, value); }
    public string CaseBattery { get => caseBattery; set => SetField(ref caseBattery, value); }
    public double BatteryPercentValue { get => batteryPercentValue; set => SetField(ref batteryPercentValue, value); }
    public double VolumeValue { get => volumeValue; set => SetField(ref volumeValue, value); }
    public bool IsConnected { get => isConnected; set => SetField(ref isConnected, value); }
    public bool HasSplitBattery { get => hasSplitBattery; set => SetField(ref hasSplitBattery, value); }
    public bool IsLowBattery { get => isLowBattery; set => SetField(ref isLowBattery, value); }
    public bool IsMuted { get => isMuted; set => SetField(ref isMuted, value); }
    public bool IsVolumeEnabled { get => isVolumeEnabled; set => SetField(ref isVolumeEnabled, value); }
    public bool IsProbing { get => isProbing; set => SetField(ref isProbing, value); }
    public bool ShowAllDevices { get => showAllDevices; set => SetField(ref showAllDevices, value); }
    public bool AllowExperimentalRcsp { get => allowExperimentalRcsp; set => SetField(ref allowExperimentalRcsp, value); }
    public BitmapImage? DeviceThumbnail { get => deviceThumbnail; set => SetField(ref deviceThumbnail, value); }
    public string UpdateStatus { get => updateStatus; set => SetField(ref updateStatus, value); }
    public string? UpdateReleaseUrl { get => updateReleaseUrl; set => SetField(ref updateReleaseUrl, value); }

    public string AppVersion => "1.0.0";

    public event PropertyChangedEventHandler? PropertyChanged;

    private void SetField<T>(ref T field, T value, [CallerMemberName] string? propertyName = null)
    {
        if (EqualityComparer<T>.Default.Equals(field, value)) return;
        field = value;
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(propertyName));
    }
}
