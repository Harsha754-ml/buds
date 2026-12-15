using System.Diagnostics;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Threading;
using Windows.Devices.Bluetooth;
using Windows.Devices.Bluetooth.GenericAttributeProfile;
using Windows.Devices.Enumeration;
using Windows.Storage.Streams;

namespace Buds;
public partial class MainWindow : Window
{
    private bool updating;
    private bool scanning;
    private readonly DispatcherTimer timer = new() { Interval = TimeSpan.FromSeconds(15) };
    public MainWindow()
    {
        InitializeComponent();
        Loaded += async (_, _) => { UpdateVolume(); await RefreshDevices(); timer.Start(); };
        timer.Tick += async (_, _) => { UpdateVolume(); await RefreshDevices(); };
        Closed += (_, _) => timer.Stop();
    }
    private async void Refresh_Click(object sender, RoutedEventArgs e) => await RefreshDevices();
    private async Task RefreshDevices()
    {
        if (scanning) return;
        scanning = true;
        try
        {
            // Enumerate paired classic and LE devices; only query the standard LE Battery Service.
            var classic = await DeviceInformation.FindAllAsync(BluetoothDevice.GetDeviceSelectorFromPairingState(true));
            var le = await DeviceInformation.FindAllAsync(BluetoothLEDevice.GetDeviceSelectorFromPairingState(true));
            static bool Match(string name) => new[] { "redmi", "xiaomi", "mi true", "mi earbuds", "poco" }.Any(x => name.Contains(x, StringComparison.OrdinalIgnoreCase));
            var found = classic.FirstOrDefault(x => Match(x.Name)) ?? le.FirstOrDefault(x => Match(x.Name));
            if (found == null) { DeviceName.Text = "No earbuds found"; DeviceStatus.Text = "Pair your Redmi or Xiaomi earbuds in Windows settings."; BatteryText.Text = "—"; BatteryDetail.Text = "No supported device found."; return; }
            DeviceName.Text = found.Name;
            DeviceStatus.Text = "Paired with Windows";
            BatteryText.Text = "—";
            BatteryDetail.Text = "Battery level unavailable for this device.";
            var candidate = le.FirstOrDefault(x => x.Name.Equals(found.Name, StringComparison.OrdinalIgnoreCase));
            if (candidate == null) return;
            using var device = await BluetoothLEDevice.FromIdAsync(candidate.Id);
            if (device == null) return;
            DeviceStatus.Text = device.ConnectionStatus == BluetoothConnectionStatus.Connected ? "Connected via Bluetooth LE" : "Paired · Bluetooth LE not connected";
            var services = await device.GetGattServicesForUuidAsync(GattServiceUuids.Battery, BluetoothCacheMode.Uncached);
            if (services.Status != GattCommunicationStatus.Success) return;
            foreach (var service in services.Services)
            {
                using (service)
                {
                    var chars = await service.GetCharacteristicsForUuidAsync(GattCharacteristicUuids.BatteryLevel, BluetoothCacheMode.Uncached);
                    if (chars.Status != GattCommunicationStatus.Success) continue;
                    foreach (var characteristic in chars.Characteristics)
                    {
                        var value = await characteristic.ReadValueAsync(BluetoothCacheMode.Uncached);
                        if (value.Status != GattCommunicationStatus.Success || value.Value.Length < 1) continue;
                        using var reader = DataReader.FromBuffer(value.Value);
                        var percent = reader.ReadByte();
                        if (percent <= 100) { BatteryText.Text = $"{percent}%"; BatteryDetail.Text = "Reported by the standard Bluetooth battery service."; return; }
                    }
                }
            }
        }
        catch (Exception) { Footer.Text = "Bluetooth information could not be read. Check Windows Bluetooth settings and try again."; }
        finally { scanning = false; }
    }
    private void UpdateVolume()
    {
        try { updating = true; var volume = AudioVolume.Get(); VolumeSlider.IsEnabled = true; VolumeSlider.Value = volume * 100; VolumeText.Text = $"{volume * 100:0}%"; }
        catch { VolumeSlider.IsEnabled = false; VolumeText.Text = "—"; OutputName.Text = "No default audio output available"; }
        finally { updating = false; }
    }
    private void VolumeSlider_ValueChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
    {
        if (updating || !IsLoaded) return;
        try { AudioVolume.Set((float)(e.NewValue / 100)); VolumeText.Text = $"{e.NewValue:0}%"; }
        catch { OutputName.Text = "Could not change the output volume"; }
    }
    private static void OpenSettings(string uri) => Process.Start(new ProcessStartInfo(uri) { UseShellExecute = true });
    private void Sound_Click(object sender, RoutedEventArgs e) => OpenSettings("ms-settings:sound");
    private void Bluetooth_Click(object sender, RoutedEventArgs e) => OpenSettings("ms-settings:bluetooth");
}
