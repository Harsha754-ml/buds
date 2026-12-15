# Buds

A small native Windows companion for Redmi, Xiaomi and POCO earbuds. Buds shows paired matching devices, reads battery level when the device exposes the standard Bluetooth LE Battery Service, and controls the default Windows audio output volume.

## Compatibility and limits

Windows 10 version 2004 or later (or Windows 11), Bluetooth, and paired earbuds are required. Models that only expose battery through a proprietary protocol will show an unavailable battery; individual left, right and case levels, ANC, EQ, gestures and firmware updates are not currently supported. The volume slider controls the **default Windows output**, which may not be the earbuds. Pair and connect the earbuds using Windows Settings first. Device discovery uses name matching, so renamed or differently named devices may not appear. This is an independent project and is not affiliated with Xiaomi.

## Build and run

Install the .NET 8 SDK on Windows, then from the repository root:

```powershell
dotnet run --project Buds/Buds.csproj
```

To build a self-contained Windows x64 release:

```powershell
dotnet publish Buds/Buds.csproj -c Release -r win-x64 --self-contained true -o publish
```

Run `publish/Buds.exe`. The release workflow builds a zip on Windows when a `v*` tag is pushed, and attaches it to a GitHub Release. The binaries are unsigned; Windows may show a SmartScreen warning.

## Privacy

The application does not collect or transmit telemetry. It uses Windows Bluetooth APIs and the local default audio endpoint.

## License

MIT; see [LICENSE](LICENSE).
