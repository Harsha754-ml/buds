using System.Net.Http;
using System.Net.Http.Headers;
using System.Text.Json;

namespace Buds;

internal sealed record UpdateCheckResult(bool UpdateAvailable, string Message, string? ReleaseUrl = null);

/// <summary>
/// Opt-in GitHub Releases update checker for Windows.
/// Only sends a request when explicitly clicked by the user.
/// </summary>
internal static class UpdateChecker
{
    private const string LatestReleaseApi = "https://api.github.com/repos/Harsha754-ml/buds/releases/latest";

    private static readonly HttpClient Client = CreateClient();

    private static HttpClient CreateClient()
    {
        var client = new HttpClient { Timeout = TimeSpan.FromSeconds(10) };
        client.DefaultRequestHeaders.Accept.Add(new MediaTypeWithQualityHeaderValue("application/vnd.github+json"));
        client.DefaultRequestHeaders.UserAgent.ParseAdd("Buds-Windows/1.0.0");
        return client;
    }

    public static async Task<UpdateCheckResult> CheckAsync(string currentVersion, CancellationToken cancellationToken)
    {
        try
        {
            using var response = await Client.GetAsync(LatestReleaseApi, cancellationToken);
            if (!response.IsSuccessStatusCode)
                return new UpdateCheckResult(false, $"Update check failed (HTTP {(int)response.StatusCode}).");

            string json = await response.Content.ReadAsStringAsync(cancellationToken);
            using var doc = JsonDocument.Parse(json);
            string? tag = doc.RootElement.TryGetProperty("tag_name", out var tagProp) ? tagProp.GetString() : null;
            string? url = doc.RootElement.TryGetProperty("html_url", out var urlProp) ? urlProp.GetString() : null;

            if (string.IsNullOrWhiteSpace(tag))
                return new UpdateCheckResult(false, "Could not parse latest release tag.");

            if (CompareVersions(tag, currentVersion) > 0)
                return new UpdateCheckResult(true, $"Update available: {tag}", url ?? "https://github.com/Harsha754-ml/buds/releases");

            return new UpdateCheckResult(false, $"Up to date ({tag}).", url);
        }
        catch (OperationCanceledException)
        {
            return new UpdateCheckResult(false, "Update check timed out.");
        }
        catch (Exception ex)
        {
            return new UpdateCheckResult(false, $"Could not check updates: {ex.Message}");
        }
    }

    public static int CompareVersions(string candidate, string current)
    {
        int[] a = ParseParts(candidate);
        int[] b = ParseParts(current);
        int max = Math.Max(a.Length, b.Length);
        for (int i = 0; i < max; i++)
        {
            int av = i < a.Length ? a[i] : 0;
            int bv = i < b.Length ? b[i] : 0;
            if (av != bv) return av.CompareTo(bv);
        }
        return 0;
    }

    private static int[] ParseParts(string version)
    {
        string clean = version.Trim().TrimStart('v', 'V').Split('-', '+')[0];
        return clean.Split('.').Select(s => int.TryParse(s, out int n) ? n : 0).ToArray();
    }
}
