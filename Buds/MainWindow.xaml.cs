using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices.WindowsRuntime;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using Buds.Core;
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
    private static readonly SolidColorBrush DisconnectedBrush = Freeze(new SolidColorBrush(Color.FromRgb(0x66, 0x73, 0x6E)));
    private static readonly SolidColorBrush LowBatteryBrush = Freeze(new SolidColorBrush(Color.FromRgb(0xFF, 0x6B, 0x6B)));
    private static readonly SolidColorBrush NormalBatteryBrush = Freeze(new SolidColorBrush(Color.FromRgb(0xD0, 0xF9, 0x67)));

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

    private sealed record DeviceChoice(DeviceInformation Info, bool Connected, string Brand)
    {
        public string Label => $"{Info.Name}  ·  {(Connected ? "Connected" : "Paired")}";
    }

    public MainWindow()
    {
        InitializeComponent();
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

    private static SolidColorBrush Freeze(SolidColorBrush brush) { brush.Freeze(); return brush; }

    private async void Refresh_Click(object sender, RoutedEventArgs e) => await RefreshDevices();

    private async void ShowAllToggle_Changed(object sender, RoutedEventArgs e)
    {
        if (!IsLoaded) return;
        await RefreshDevices();
    }

    private async Task RefreshDevices()
    {
        if (scanning) return;
        scanning = true;
        try
        {
            var classic = await FindDevices(BluetoothDevice.GetDeviceSelectorFromPairingState(true));
            static bool IsConnected(DeviceInformation d) =>
                d.Properties.TryGetValue("System.Devices.Aep.IsConnected", out var v) && v is bool connected && connected;

            static uint? GetMajorClass(DeviceInformation d)
            {
                if (d.Properties.TryGetValue("System.Devices.Aep.Bluetooth.Cod.Major", out var v) && v != null)
                {
                    if (uint.TryParse(v.ToString(), out uint parsed)) return parsed;
                }
                return null;
            }

            lastDevices = classic.ToList();
            bool includeAll = ShowAllToggle.IsChecked == true;

            var choices = lastDevices
                .Where(d => !string.IsNullOrWhiteSpace(d.Name))
                .Where(d => includeAll || DeviceClassifier.IsLikelyAudioDevice(d.Name, GetMajorClass(d)))
                .GroupBy(d => d.Name, StringComparer.OrdinalIgnoreCase)
                .Select(g =>
                {
                    var best = g.OrderByDescending(IsConnected).First();
                    return new DeviceChoice(best, g.Any(IsConnected), DeviceClassifier.DetectBrandLabel(best.Name));
                })
                .OrderByDescending(c => c.Connected)
                .ThenBy(c => c.Info.Name, StringComparer.OrdinalIgnoreCase)
                .ToList();

            var selectedName = (DevicePicker.SelectedItem as DeviceChoice)?.Info.Name;
            var selected = choices.FirstOrDefault(x => userSelected && x.Info.Name == selectedName)
                ?? choices.FirstOrDefault(x => x.Info.Name == selectedName && x.Connected)
                ?? choices.FirstOrDefault(x => x.Connected)
                ?? choices.FirstOrDefault(x => x.Info.Name == selectedName)
                ?? choices.FirstOrDefault();

            // Avoid re-assigning ItemsSource if list hasn't changed so an open dropdown never flickers.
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
            DeviceName.Text = "Couldn’t load devices";
            DeviceStatus.Text = "Try refreshing or check Bluetooth settings.";
            Footer.Text = $"Bluetooth error: {ex.Message}";
        }
        finally
        {
            scanning = false;
        }
    }

    private void ShowEmptyState()
    {
        BrandText.Text = "Universal Audio";
        DeviceName.Text = "No earphones found";
        DeviceStatus.Text = "Pair any Bluetooth earphones in Windows, or toggle “Show all paired devices”.";
        StatusDot.Fill = DisconnectedBrush;
        BatteryText.Text = "—";
        BatteryBar.Value = 0;
        BatteryDetail.Text = "Waiting for a paired Bluetooth device.";
        SplitBatteryGrid.Visibility = Visibility.Collapsed;
        DeviceImage.Source = null;
        FallbackLogo.Visibility = Visibility.Visible;
    }

    private static async Task<IReadOnlyList<DeviceInformation>> FindDevices(string selector)
    {
        try
        {
            return (await DeviceInformation.FindAllAsync(selector, DeviceProperties)).ToList();
        }
        catch (Exception ex)
        {
            Debug.WriteLine($"Extended device properties unavailable: {ex.Message}");
            return (await DeviceInformation.FindAllAsync(selector)).ToList();
        }
    }

    private async void DevicePicker_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (choosing || DevicePicker.SelectedItem is not DeviceChoice choice) return;
        userSelected = true;
        SplitBatteryGrid.Visibility = Visibility.Collapsed;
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
            BrandText.Text = selected.Brand;
            DeviceName.Text = found.Name;
            DeviceStatus.Text = selected.Connected ? "Connected" : "Paired · not connected";
            StatusDot.Fill = selected.Connected ? ConnectedBrush : DisconnectedBrush;
            Footer.Text = "Universal mode: supports any Bluetooth earphone brand.";

            await LoadThumbnailCachedAsync(found, myVersion);
            if (myVersion != selectionVersion || ct.IsCancellationRequested) return;

            // Layer 1: Windows System.Devices.BatteryLife property
            foreach (var item in devices
                .Where(x => x.Name.Equals(found.Name, StringComparison.OrdinalIgnoreCase))
                .OrderByDescending(x => x.Id == found.Id))
            {
                if (item.Properties.TryGetValue("System.Devices.BatteryLife", out var battery)
                    && battery != null
                    && int.TryParse(battery.ToString(), out int percent)
                    && percent is >= 0 and <= 100)
                {
                    ApplyBattery(percent, "Battery reported by Windows.");
                    return;
                }
            }

            if (!selected.Connected)
            {
                ApplyBattery(null, "Connect earbuds to read live battery level.");
                return;
            }

            using var classic = await BluetoothDevice.FromIdAsync(found.Id).AsTask(ct);
            if (classic == null || classic.ConnectionStatus != BluetoothConnectionStatus.Connected)
            {
                ApplyBattery(null, "Battery unavailable while disconnected.");
                return;
            }

            // Layer 2: Cached DEVPKEY_Bluetooth_Battery across HFP / BTHENUM / BTHLE nodes
            var hfpResult = await Task.Run(() => WindowsBattery.ReadHandsFreeLevel(classic.BluetoothAddress), ct);
            if (myVersion != selectionVersion || ct.IsCancellationRequested) return;

            if (hfpResult != null)
            {
                ApplyBattery(hfpResult.Percent, $"Battery via {hfpResult.Source}.");
                return;
            }

            // Layer 3: Standard BLE GATT Battery Service (0x180F / 0x2A19) fallback
            var gattResult = await WindowsBattery.ReadBleGattBatteryAsync(classic.BluetoothAddress, ct);
            if (myVersion != selectionVersion || ct.IsCancellationRequested) return;

            if (gattResult != null)
            {
                ApplyBattery(gattResult.Percent, $"Battery via {gattResult.Source}.");
                return;
            }

            ApplyBattery(null, "Standard battery unavailable. Try “Check split battery / GATT”.");
        }
        catch (OperationCanceledException) { }
        catch (Exception ex)
        {
            Debug.WriteLine($"ShowDevice error: {ex.Message}");
            Footer.Text = "Bluetooth info could not be read. Check Windows Bluetooth settings.";
        }
    }

    private void ApplyBattery(int? percent, string detail)
    {
        BatteryDetail.Text = detail;
        if (percent is int p)
        {
            BatteryText.Text = $"{p}%";
            BatteryText.Foreground = p <= 20 ? LowBatteryBrush : NormalBatteryBrush;
            BatteryBar.Foreground = BatteryText.Foreground;
            BatteryBar.Value = p;
        }
        else
        {
            BatteryText.Text = "—";
            BatteryText.Foreground = NormalBatteryBrush;
            BatteryBar.Value = 0;
        }
    }

    private async Task LoadThumbnailCachedAsync(DeviceInformation found, int myVersion)
    {
        if (thumbnailCache.TryGetValue(found.Id, out var cached))
        {
            DeviceImage.Source = cached;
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
                bitmap.BeginInit();
                bitmap.CacheOption = BitmapCacheOption.OnLoad;
                bitmap.StreamSource = stream;
                bitmap.EndInit();
                bitmap.Freeze();
            }
        }
        catch (Exception ex)
        {
            Debug.WriteLine($"Thumbnail unavailable: {ex.Message}");
        }

        // Bound cache size.
        if (thumbnailCache.Count > 64) thumbnailCache.Clear();
        thumbnailCache[found.Id] = bitmap;

        if (myVersion == selectionVersion)
        {
            DeviceImage.Source = bitmap;
            FallbackLogo.Visibility = bitmap == null ? Visibility.Visible : Visibility.Collapsed;
        }
    }

    private async void Probe_Click(object sender, RoutedEventArgs e)
    {
        if (DevicePicker.SelectedItem is not DeviceChoice selected || !selected.Connected)
        {
            ProbeStatus.Text = "Connect your earbuds before checking split levels or GATT.";
            return;
        }

        ProbeButton.IsEnabled = false;
        ProbeStatus.Text = "Probing control channel & BLE GATT…";
        try
        {
            using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(8));
            var result = await DeviceSnapshot.ReadAsync(selected.Info.Id, timeout.Token);
            ProbeStatus.Text = result.Protocol != null ? $"[{result.Protocol}] {result.Message}" : result.Message;

            if (result.SplitBattery is { HasAny: true } split)
            {
                LeftBatteryText.Text = split.Left.Format();
                RightBatteryText.Text = split.Right.Format();
                CaseBatteryText.Text = split.Case.Format();
                SplitBatteryGrid.Visibility = Visibility.Visible;

                var best = new[] { split.Left.Percent, split.Right.Percent }.Where(p => p.HasValue).Select(p => p!.Value).ToList();
                if (best.Count > 0) ApplyBattery(best.Min(), "Split battery read via RFCOMM RCSP.");
            }
        }
        catch (OperationCanceledException)
        {
            ProbeStatus.Text = "The earbuds did not respond in time (not all brands support RFCOMM RCSP).";
        }
        catch (Exception ex)
        {
            Debug.WriteLine($"Probe error: {ex.Message}");
            ProbeStatus.Text = "Could not open control channel. Close other companion apps and try again.";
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
            VolumeSlider.IsEnabled = true;
            MuteButton.IsEnabled = true;
            VolumeSlider.Value = status.Volume * 100.0;
            VolumeText.Text = isMuted ? "MUTED" : $"{status.Volume * 100.0:0}%";
            MuteButton.Content = isMuted ? "Unmute" : "Mute";
            OutputName.Text = status.OutputName;
        }
        catch
        {
            VolumeSlider.IsEnabled = false;
            MuteButton.IsEnabled = false;
            VolumeText.Text = "—";
            OutputName.Text = "No default audio output available";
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
                MuteButton.Content = "Mute";
            }
            VolumeText.Text = $"{e.NewValue:0}%";
        }
        catch
        {
            OutputName.Text = "Could not change the output volume";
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
            OutputName.Text = "Could not toggle mute state";
        }
    }

    private static void OpenSettings(string uri)
    {
        try { Process.Start(new ProcessStartInfo(uri) { UseShellExecute = true }); }
        catch (Exception ex) { Debug.WriteLine($"Failed to open {uri}: {ex.Message}"); }
    }

    private void Sound_Click(object sender, RoutedEventArgs e) => OpenSettings("ms-settings:sound");
    private void Bluetooth_Click(object sender, RoutedEventArgs e) => OpenSettings("ms-settings:bluetooth");
}
