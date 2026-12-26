using System.Diagnostics;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using Buds.Core;
using Buds.ViewModels;
using Windows.Devices.Bluetooth;
using Windows.Devices.Enumeration;
using Windows.Storage.Streams;

namespace Buds;

public partial class MainWindow : Window
{
    private static readonly string[] DeviceProperties =
    [
        "System.Devices.Aep.IsConnected",
        "System.Devices.BatteryLife",
        "System.Devices.Aep.Bluetooth.Cod.Major"
    ];

    private static readonly SolidColorBrush ConnectedBrush = Freeze(new SolidColorBrush(Color.FromRgb(0x7C, 0xE0, 0xB5)));
    private static readonly SolidColorBrush DisconnectedBrush = Freeze(new SolidColorBrush(Color.FromRgb(0x98, 0xA3, 0xAD)));
    private static readonly SolidColorBrush LowBrush = Freeze(new SolidColorBrush(Color.FromRgb(0xFF, 0x6B, 0x6B)));
    private static readonly SolidColorBrush AccentBrush = Freeze(new SolidColorBrush(Color.FromRgb(0xD0, 0xF9, 0x67)));

    private readonly MainViewModel vm = new();
    private readonly DispatcherTimer timer = new() { Interval = TimeSpan.FromSeconds(15) };
    private readonly Dictionary<string, BitmapImage?> thumbnailCache = new(StringComparer.Ordinal);

    private bool updatingVolume;
    private bool isMuted;
    private bool scanning;
    private bool choosing;
    private bool userSelected;
    private int selectionVersion;
    private List<DeviceInformation> lastDevices = [];
    private List<DeviceChoice> lastChoices = [];
    private CancellationTokenSource? activeLoadCts;

    public MainWindow()
    {
        InitializeComponent();
        DataContext = vm;
        Loaded += async (_, _) => { UpdateVolume(); await RefreshDevices(); timer.Start(); };
        timer.Tick += async (_, _) => { UpdateVolume(); await RefreshDevices(); };
        Closed += (_, _) =>
        {
            timer.Stop();
            activeLoadCts?.Cancel();
            activeLoadCts?.Dispose();
            AudioVolume.Release();
        };
    }

    private static SolidColorBrush Freeze(SolidColorBrush b) { b.Freeze(); return b; }

    private async void Refresh_Click(object sender, RoutedEventArgs e) => await RefreshDevices();
    private async void ShowAllToggle_Changed(object sender, RoutedEventArgs e) { if (IsLoaded) await RefreshDevices(); }

    private async Task RefreshDevices()
    {
        if (scanning) return;
        scanning = true;
        try
        {
            var classic = await FindDevices(BluetoothDevice.GetDeviceSelectorFromPairingState(true));
            static bool IsConnected(DeviceInformation d) =>
                d.Properties.TryGetValue("System.Devices.Aep.IsConnected", out var v) && v is bool c && c;
            static uint? GetMajorClass(DeviceInformation d) =>
                d.Properties.TryGetValue("System.Devices.Aep.Bluetooth.Cod.Major", out var v) && v != null && uint.TryParse(v.ToString(), out uint p) ? p : null;

            lastDevices = classic.ToList();
            var choices = lastDevices
                .Where(d => !string.IsNullOrWhiteSpace(d.Name))
                .Where(d => vm.ShowAllDevices || DeviceClassifier.IsLikelyAudioDevice(d.Name, GetMajorClass(d)))
                .GroupBy(d => d.Name, StringComparer.OrdinalIgnoreCase)
                .Select(g =>
                {
                    var best = g.OrderByDescending(IsConnected).First();
                    return new DeviceChoice(
                        best,
                        g.Any(IsConnected),
                        DeviceClassifier.DetectBrandLabel(best.Name),
                        CompatibilityRegistry.Match(best.Name));
                })
                .OrderByDescending(c => c.Connected)
                .ThenBy(c => c.Info.Name, StringComparer.OrdinalIgnoreCase)
                .ToList();

            string? selectedName = (DevicePicker.SelectedItem as DeviceChoice)?.Info.Name;
            var selected = choices.FirstOrDefault(x => userSelected && x.Info.Name == selectedName)
                ?? choices.FirstOrDefault(x => x.Info.Name == selectedName && x.Connected)
                ?? choices.FirstOrDefault(x => x.Connected)
                ?? choices.FirstOrDefault(x => x.Info.Name == selectedName)
                ?? choices.FirstOrDefault();

            bool listChanged = choices.Count != lastChoices.Count
                || !choices.Zip(lastChoices).All(p => p.First.Info.Id == p.Second.Info.Id && p.First.Connected == p.Second.Connected);

            if (listChanged)
            {
                choosing = true;
                DevicePicker.ItemsSource = choices;
                lastChoices = choices;
                DevicePicker.SelectedItem = selected;
                choosing = false;
            }

            if (selected == null)
            {
                ShowEmptyState();
                return;
            }

            await ShowDevice(selected, lastDevices);
        }
        catch (Exception ex)
        {
            vm.DeviceName = "Could not load Bluetooth devices";
            vm.DeviceStatus = "Check Bluetooth settings and refresh.";
            vm.ProbeStatus = $"Bluetooth error: {ex.Message}";
        }
        finally
        {
            scanning = false;
        }
    }

    private void ShowEmptyState()
    {
        vm.BrandLabel = "Universal Audio";
        vm.CompatibilityText = "";
        vm.DeviceName = "No audio devices found";
        vm.DeviceStatus = "Pair headphones in Windows or show all paired devices.";
        StatusDot.Fill = DisconnectedBrush;
        ApplyBattery(null, "Waiting for a paired device.", null);
        vm.HasSplitBattery = false;
        vm.DeviceThumbnail = null;
        FallbackLogo.Visibility = Visibility.Visible;
    }

    private static async Task<IReadOnlyList<DeviceInformation>> FindDevices(string selector)
    {
        try { return (await DeviceInformation.FindAllAsync(selector, DeviceProperties)).ToList(); }
        catch { return (await DeviceInformation.FindAllAsync(selector)).ToList(); }
    }

    private async void DevicePicker_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (choosing || DevicePicker.SelectedItem is not DeviceChoice choice) return;
        userSelected = true;
        vm.HasSplitBattery = false;
        vm.ProbeStatus = "Read-only diagnostics ready.";
        await ShowDevice(choice, lastDevices);
    }

    private async Task ShowDevice(DeviceChoice selected, IEnumerable<DeviceInformation> devices)
    {
        int myVersion = Interlocked.Increment(ref selectionVersion);
        activeLoadCts?.Cancel();
        activeLoadCts?.Dispose();
        activeLoadCts = new CancellationTokenSource();
        var ct = activeLoadCts.Token;

        try
        {
            var found = selected.Info;
            vm.BrandLabel = selected.Brand;
            vm.CompatibilityText = selected.Compatibility.SupportLevel.ToString();
            vm.DeviceName = found.Name;
            vm.IsConnected = selected.Connected;
            vm.DeviceStatus = selected.Connected ? "Connected" : "Paired · disconnected";
            StatusDot.Fill = selected.Connected ? ConnectedBrush : DisconnectedBrush;

            await LoadThumbnailCachedAsync(found, myVersion);
            if (myVersion != selectionVersion || ct.IsCancellationRequested) return;

            foreach (var item in devices.Where(x => x.Name.Equals(found.Name, StringComparison.OrdinalIgnoreCase)).OrderByDescending(x => x.Id == found.Id))
            {
                if (item.Properties.TryGetValue("System.Devices.BatteryLife", out var battery)
                    && battery != null && int.TryParse(battery.ToString(), out int pct) && pct is >= 0 and <= 100)
                {
                    ApplyBattery(pct, "OS battery property", DateTimeOffset.Now);
                    return;
                }
            }

            if (!selected.Connected)
            {
                ApplyBattery(null, "Connect device to read battery.", null);
                return;
            }

            using var classic = await BluetoothDevice.FromIdAsync(found.Id).AsTask(ct);
            if (classic == null || classic.ConnectionStatus != BluetoothConnectionStatus.Connected)
            {
                ApplyBattery(null, "Battery unavailable while disconnected.", null);
                return;
            }

            var hfp = await Task.Run(() => WindowsBattery.ReadHandsFreeLevel(classic.BluetoothAddress), ct);
            if (myVersion != selectionVersion || ct.IsCancellationRequested) return;
            if (hfp != null)
            {
                ApplyBattery(hfp.Percent, $"Source: {hfp.Source}", DateTimeOffset.Now);
                return;
            }

            var gatt = await WindowsBattery.ReadBleGattBatteryAsync(classic.BluetoothAddress, ct);
            if (myVersion != selectionVersion || ct.IsCancellationRequested) return;
            if (gatt != null)
            {
                ApplyBattery(gatt.Percent, $"Source: {gatt.Source}", DateTimeOffset.Now);
                return;
            }

            ApplyBattery(null, "Battery unavailable from Windows. Try Diagnostics probe.", null);
        }
        catch (OperationCanceledException) { }
        catch (Exception ex)
        {
            Debug.WriteLine($"ShowDevice error: {ex.Message}");
            vm.ProbeStatus = "Could not read Bluetooth details.";
        }
    }

    private void ApplyBattery(int? percent, string detail, DateTimeOffset? updatedAt)
    {
        vm.BatteryDetail = detail;
        vm.LastUpdatedText = updatedAt is DateTimeOffset ts ? $"Updated {ts:HH:mm:ss}" : "";
        if (percent is int p)
        {
            vm.BatteryText = $"{p}%";
            vm.BatteryPercentValue = p;
            var brush = p <= 20 ? LowBrush : AccentBrush;
            BatteryReadout.Foreground = brush;
            BatteryBar.Foreground = brush;
        }
        else
        {
            vm.BatteryText = "—";
            vm.BatteryPercentValue = 0;
            BatteryReadout.Foreground = AccentBrush;
            BatteryBar.Foreground = AccentBrush;
        }
    }

    private async Task LoadThumbnailCachedAsync(DeviceInformation found, int myVersion)
    {
        if (thumbnailCache.TryGetValue(found.Id, out var cached))
        {
            vm.DeviceThumbnail = cached;
            FallbackLogo.Visibility = cached == null ? Visibility.Visible : Visibility.Collapsed;
            return;
        }
        BitmapImage? bitmap = null;
        try
        {
            var thumbnail = await found.GetThumbnailAsync();
            if (thumbnail != null && thumbnail.Size > 0)
            {
                using var reader = new DataReader(thumbnail.GetInputStreamAt(0));
                uint length = await reader.LoadAsync((uint)thumbnail.Size);
                byte[] bytes = new byte[length];
                reader.ReadBytes(bytes);
                using var stream = new MemoryStream(bytes);
                bitmap = new BitmapImage();
                bitmap.BeginInit(); bitmap.CacheOption = BitmapCacheOption.OnLoad; bitmap.StreamSource = stream; bitmap.EndInit(); bitmap.Freeze();
            }
        }
        catch { }

        if (thumbnailCache.Count > 64) thumbnailCache.Clear();
        thumbnailCache[found.Id] = bitmap;

        if (myVersion == selectionVersion)
        {
            vm.DeviceThumbnail = bitmap;
            FallbackLogo.Visibility = bitmap == null ? Visibility.Visible : Visibility.Collapsed;
        }
    }

    private async void Probe_Click(object sender, RoutedEventArgs e)
    {
        if (DevicePicker.SelectedItem is not DeviceChoice selected || !selected.Connected)
        {
            vm.ProbeStatus = "Connect your device before running a probe.";
            return;
        }

        ProbeButton.IsEnabled = false;
        vm.ProbeStatus = "Checking standard BLE Battery and gated RCSP protocol…";
        try
        {
            using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(8));
            var result = await DeviceSnapshot.ReadAsync(selected.Info.Id, vm.AllowExperimentalRcsp, timeout.Token);
            vm.ProbeStatus = $"[{result.Stage}] {result.Message}";

            if (result.SplitBattery is { HasAny: true } split)
            {
                vm.LeftBattery = split.Left.Format();
                vm.RightBattery = split.Right.Format();
                vm.CaseBattery = split.Case.Format();
                vm.HasSplitBattery = true;

                var best = new[] { split.Left.Percent, split.Right.Percent }.Where(p => p.HasValue).Select(p => p!.Value).ToList();
                if (best.Count > 0) ApplyBattery(best.Min(), "Source: RFCOMM RCSP", DateTimeOffset.Now);
            }
        }
        catch (OperationCanceledException)
        {
            vm.ProbeStatus = "[TimedOut] No response in time.";
        }
        catch (Exception ex)
        {
            vm.ProbeStatus = $"Probe failed: {ex.Message}";
        }
        finally
        {
            ProbeButton.IsEnabled = true;
        }
    }

    private void UpdateVolume()
    {
        try
        {
            updatingVolume = true;
            var status = AudioVolume.GetStatus();
            isMuted = status.Muted;
            vm.IsVolumeEnabled = true;
            vm.VolumeValue = status.Volume * 100.0;
            vm.VolumeText = isMuted ? "Muted" : $"{status.Volume * 100.0:0}%";
            vm.MuteLabel = isMuted ? "Unmute" : "Mute";
            vm.OutputName = status.OutputName;
        }
        catch
        {
            vm.IsVolumeEnabled = false;
            vm.VolumeText = "—";
            vm.OutputName = "No default audio output available";
        }
        finally
        {
            updatingVolume = false;
        }
    }

    private void VolumeSlider_ValueChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
    {
        if (updatingVolume || !IsLoaded) return;
        try
        {
            AudioVolume.Set((float)(e.NewValue / 100.0));
            if (isMuted && e.NewValue > 0)
            {
                AudioVolume.SetMute(false);
                isMuted = false;
                vm.MuteLabel = "Mute";
            }
            vm.VolumeText = $"{e.NewValue:0}%";
        }
        catch
        {
            vm.OutputName = "Could not change output volume";
        }
    }

    private void Mute_Click(object sender, RoutedEventArgs e)
    {
        try
        {
            isMuted = !isMuted;
            AudioVolume.SetMute(isMuted);
            UpdateVolume();
        }
        catch
        {
            vm.OutputName = "Could not toggle mute";
        }
    }

    private static void OpenSettings(string uri)
    {
        try { Process.Start(new ProcessStartInfo(uri) { UseShellExecute = true }); }
        catch { }
    }

    private void Sound_Click(object sender, RoutedEventArgs e) => OpenSettings("ms-settings:sound");
    private void Bluetooth_Click(object sender, RoutedEventArgs e) => OpenSettings("ms-settings:bluetooth");

    private async void CheckUpdates_Click(object sender, RoutedEventArgs e)
    {
        CheckUpdatesButton.IsEnabled = false;
        vm.UpdateStatus = "Checking GitHub Releases…";
        try
        {
            using var cts = new CancellationTokenSource(TimeSpan.FromSeconds(10));
            var result = await UpdateChecker.CheckAsync(vm.AppVersion, cts.Token);
            vm.UpdateStatus = result.Message;
            vm.UpdateReleaseUrl = result.ReleaseUrl;
            if (result.UpdateAvailable && result.ReleaseUrl != null)
                OpenSettings(result.ReleaseUrl);
        }
        finally
        {
            CheckUpdatesButton.IsEnabled = true;
        }
    }

    private void OpenReleases_Click(object sender, RoutedEventArgs e) =>
        OpenSettings(vm.UpdateReleaseUrl ?? "https://github.com/Harsha754-ml/buds/releases");
}
