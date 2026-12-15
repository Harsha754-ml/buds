# Buds

A small native Windows companion for Redmi, Xiaomi and POCO earbuds. Buds shows paired matching devices, reads the battery level reported by Windows when available, including a Windows hands-free audio battery fallback, and controls the default Windows audio output volume.

## Compatibility and limits

Windows 10 version 2004 or later (or Windows 11), Bluetooth, and paired earbuds are required. Devices that do not report a battery level through Windows will show an unavailable battery; individual left, right and case levels, ANC, EQ, gestures and firmware updates are not currently supported. The volume slider controls the **default Windows output**, which may not be the earbuds. Pair and connect the earbuds using Windows Settings first. The app shows a Windows-provided device thumbnail when available; Windows may supply a generic icon instead of a model-specific photo. Device discovery uses name matching, so renamed or differently named devices may not appear. This is an independent project and is not affiliated with Xiaomi.

## Build and run

Install the .NET 8 SDK on Windows, then from the repository root:

```powershell
dotnet run --project Buds/Buds.csproj
```

To build the smaller Windows x64 release (requires the .NET 8 Desktop Runtime):

```powershell
dotnet publish Buds/Buds.csproj -c Release -r win-x64 --self-contained false -o publish
```

Install the [.NET 8 Desktop Runtime for Windows x64](https://dotnet.microsoft.com/download/dotnet/8.0), then run `publish/Buds.exe`. The release workflow builds a zip on Windows when a `v*` tag is pushed, and attaches it to a GitHub Release. The binaries are unsigned; Windows may show a SmartScreen warning.

## Development status

The codec in `Buds.Core` is an independently testable experimental implementation of the documented frame structure. The optional separate-battery check sends a read-only device-information request over RFCOMM and closes the channel afterward. It has not been verified on Redmi Buds 4 Active. Separate battery values may be unavailable; ANC and EQ are not implemented. The app remains WPF; the requested WinUI migration and RFCOMM session are not complete.

Run codec tests with `dotnet test Buds.Core.Tests/Buds.Core.Tests.csproj -c Release`.

## Privacy

The application does not collect or transmit telemetry. It uses Windows Bluetooth APIs and the local default audio endpoint.

## License

MIT; see [LICENSE](LICENSE).
