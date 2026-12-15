using System.Diagnostics;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Threading;
using System.Windows.Media.Imaging;
using System.Runtime.InteropServices.WindowsRuntime;
using Windows.Devices.Bluetooth;
using Windows.Devices.Enumeration;
using Windows.Storage.Streams;

namespace Buds;
public partial class MainWindow : Window
{
    private bool updating;
    private bool scanning;
    private bool choosing;
    private bool userSelected;
    private List<DeviceInformation> lastDevices = new();
    private sealed record DeviceChoice(DeviceInformation Info, bool Connected)
    {
        public string Label => Info.Name + (Connected ? "  ·  Connected" : "  ·  Paired");
    }
    private static readonly string[] Properties = { "System.Devices.Aep.IsConnected", "System.Devices.BatteryLife" };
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
            var classic = await FindDevices(BluetoothDevice.GetDeviceSelectorFromPairingState(true));
            static bool Match(string name) => new[] { "redmi", "xiaomi", "mi true", "mi earbuds", "poco" }.Any(x => name.Contains(x, StringComparison.OrdinalIgnoreCase));
            static bool Connected(DeviceInformation d) => d.Properties.TryGetValue("System.Devices.Aep.IsConnected", out var v) && v is bool connected && connected;
            lastDevices = classic.ToList();
            var choices = lastDevices.Where(x => Match(x.Name))
                .GroupBy(x => x.Name, StringComparer.OrdinalIgnoreCase)
                .Select(g => new DeviceChoice(g.OrderByDescending(Connected).First(), g.Any(Connected)))
                .OrderByDescending(x => x.Connected).ThenBy(x => x.Info.Name).ToList();
            // Default to a connected device; retain an explicit selection across refreshes.
            var selectedName = (DevicePicker.SelectedItem as DeviceChoice)?.Info.Name;
            var selected = choices.FirstOrDefault(x => userSelected && x.Info.Name == selectedName)
                ?? choices.FirstOrDefault(x => x.Info.Name == selectedName && x.Connected)
                ?? choices.FirstOrDefault(x => x.Connected)
                ?? choices.FirstOrDefault(x => x.Info.Name == selectedName)
                ?? choices.FirstOrDefault();
            choosing = true;
            DevicePicker.ItemsSource = choices;
            DevicePicker.SelectedItem = selected;
            choosing = false;
            if (selected == null) { DeviceName.Text = "No earbuds found"; DeviceStatus.Text = "Pair your Redmi or Xiaomi earbuds in Windows settings."; BatteryText.Text = "—"; BatteryDetail.Text = "No supported device found."; DeviceImage.Source = null; return; }
            await ShowDevice(selected, lastDevices);
        }
        catch (Exception ex) { DeviceName.Text = "Couldn’t load devices"; DeviceStatus.Text = "Try refreshing or check Bluetooth settings."; Footer.Text = $"Bluetooth error: {ex.Message}"; }
        finally { scanning = false; }
    }
    private static async Task<IReadOnlyList<DeviceInformation>> FindDevices(string selector)
    {
        // Unsupported property names can cause Windows to reject the whole query.
        try { return (await DeviceInformation.FindAllAsync(selector, Properties)).ToList(); }
        catch (Exception ex) { Debug.WriteLine($"Additional device properties unavailable: {ex.Message}"); return (await DeviceInformation.FindAllAsync(selector)).ToList(); }
    }
    private async void DevicePicker_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (choosing || DevicePicker.SelectedItem is not DeviceChoice choice) return;
        userSelected = true;
        await ShowDevice(choice, lastDevices);
    }
    private async Task ShowDevice(DeviceChoice selected, IEnumerable<DeviceInformation> devices)
    {
        try
        {
            var found = selected.Info;
            Footer.Text = "Pair and connect your earbuds in Windows first.";
            DeviceName.Text = found.Name;
            DeviceStatus.Text = selected.Connected ? "Connected" : "Paired · not connected";
            BatteryText.Text = "—";
            BatteryDetail.Text = "Battery level unavailable for this device.";
            DeviceImage.Source = null;
            try
            {
                var thumbnail = await found.GetThumbnailAsync();
                if (thumbnail != null)
                {
                    using var reader = new DataReader(thumbnail.GetInputStreamAt(0));
                    var length = await reader.LoadAsync((uint)thumbnail.Size);
                    var bytes = new byte[length];
                    reader.ReadBytes(bytes);
                    using var stream = new System.IO.MemoryStream(bytes);
                    var bitmap = new BitmapImage();
                    bitmap.BeginInit(); bitmap.CacheOption = BitmapCacheOption.OnLoad; bitmap.StreamSource = stream; bitmap.EndInit(); bitmap.Freeze();
                    DeviceImage.Source = bitmap;
                }
            }
            catch (Exception ex) { Debug.WriteLine($"Device thumbnail unavailable: {ex.Message}"); }
            foreach (var item in devices.Where(x => x.Name.Equals(found.Name, StringComparison.OrdinalIgnoreCase)).OrderByDescending(x => x.Id == found.Id))
            {
                if (item.Properties.TryGetValue("System.Devices.BatteryLife", out var battery) && battery != null && int.TryParse(battery.ToString(), out var percent) && percent is >= 0 and <= 100)
                {
                    BatteryText.Text = $"{percent}%"; BatteryDetail.Text = "Battery level reported by Windows."; return;
                }
            }
            using var classic = await BluetoothDevice.FromIdAsync(found.Id);
            if (classic == null || classic.ConnectionStatus != BluetoothConnectionStatus.Connected) return;
            int? hfpLevel = await Task.Run(() => WindowsBattery.ReadHandsFreeLevel(classic.BluetoothAddress));
            if (DevicePicker.SelectedItem is DeviceChoice current && current.Info.Id == found.Id && hfpLevel is int level)
            {
                BatteryText.Text = $"{level}%";
                BatteryDetail.Text = "Battery reported by Windows hands-free audio.";
            }
        }
        catch (Exception) { Footer.Text = "Bluetooth information could not be read. Check Windows Bluetooth settings and try again."; }
    }
    private async void Probe_Click(object sender, RoutedEventArgs e)
    {
        if (DevicePicker.SelectedItem is not DeviceChoice selected || !selected.Connected)
        {
            ProbeStatus.Text = "Connect your earbuds before checking separate levels.";
            return;
        }
        ProbeButton.IsEnabled = false;
        ProbeStatus.Text = "Checking the earbuds’ control channel…";
        try
        {
            using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(8));
            ProbeStatus.Text = await DeviceSnapshot.ReadAsync(selected.Info.Id, timeout.Token);
        }
        catch (OperationCanceledException) { ProbeStatus.Text = "The earbuds did not respond in time."; }
        catch (Exception ex) { Debug.WriteLine($"Control channel check failed: {ex.Message}"); ProbeStatus.Text = "Could not open the control channel. Close other earbud apps and try again."; }
        finally { ProbeButton.IsEnabled = true; }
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
