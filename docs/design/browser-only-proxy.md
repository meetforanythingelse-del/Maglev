# Browser-only one-tap free proxy

## Goal

Add an optional, user-controlled proxy for the built-in Maglev DL browser. The proxy must never start automatically and must not be a device-wide VPN.

The existing browser remains the browser. The existing magnet-link interception and add-torrent flow remain the downloader handoff; do not import the 1DM APK or duplicate its application.

## User experience

- Add a clearly visible proxy control to the browser toolbar/menu.
- Initial state is **Off**.
- Tapping **Connect** fetches candidate public HTTP proxies from a documented free-proxy source, validates candidates with bounded timeouts, and attempts to apply one to Android WebView.
- Show **Connecting**, **Connected** (including proxy host/port and last check time), or **Unavailable**. Never show Connected until WebView proxy application succeeds and a browser request probe succeeds.
- Tapping **Disconnect** clears the WebView proxy and returns to direct browsing.
- If the proxy fails, do not silently fall back while showing Connected. Tell the user and offer direct browsing explicitly.
- Preserve the user's existing browser tabs, history, bookmarks, and magnet handoff.

## Scope boundaries

- Android WebView traffic only. AndroidX ProxyController is process-wide and therefore affects every WebView in this app while enabled, not just the visible tab. It does not affect native sockets, OkHttp engine requests, Debrid-Link API calls, or other apps. Do not add Android VPNService, VPN permission, or change system proxy settings.
- Do not route Debrid-Link API calls, torrent/debrid jobs, native downloads, or other app networking through this proxy.
- Do not intercept or rewrite magnet URIs. A tapped magnet continues through the existing browser magnet handler to the Add Torrent flow.
- Proxy selection is explicit per session; no automatic connection on app launch or browser open.

## Security and reliability

- Public free proxies are untrusted. They can observe destination IPs/domains and unencrypted HTTP traffic, inject content into HTTP pages, and may log requests. HTTPS content remains protected by TLS unless the user ignores certificate warnings (the app must not permit that).
- Show a clear warning before first use. Do not describe a public proxy as a VPN, anonymity guarantee, or secure tunnel.
- Accept only syntactically valid host/port candidates from the chosen source. Never accept proxy URLs containing credentials from an untrusted feed.
- Use HTTPS for the proxy-list API and probe endpoints. Bound response sizes, timeouts, and candidate count. Do not persist browsing credentials or cookies in proxy-selection telemetry.
- Keep HTTPS certificate validation strict. Never install a proxy CA certificate or disable TLS verification.
- Proxy source outages or stale candidates must leave the proxy Off, not wedge browser startup.

## Android implementation notes

- Use AndroidX WebKit WebView ProxyController only if the installed WebView package reports proxy override support. Its override is process-wide for WebViews, so confirm the app has no unrelated WebViews that should bypass it.
- Apply and clear proxy overrides asynchronously and serialize transitions. Re-apply the selected state when WebView process restarts if appropriate, but never auto-connect after app relaunch.
- If unsupported, show a clear unsupported message and keep direct browsing. Do not substitute a VPN.
- Validate the actual behavior on a physical Android device, including redirects, downloads, magnet-link taps, private tabs, and direct browsing after disconnect.

## Acceptance criteria

1. Proxy is Off on fresh install and after app relaunch.
2. No VPN permission or VPN service is added.
3. Proxy Connect/Disconnect affects browser WebView requests only; Debrid-Link requests and native download traffic remain direct.
4. The UI never reports Connected until the WebView override and a browser request probe succeed.
5. Disconnect clears the override and a subsequent browser request uses the direct route.
6. Proxy failure never blocks the user from choosing direct browsing.
7. Existing browser magnet interception still opens the existing Add Torrent flow, and the selected debrid provider remains unchanged.
8. Tests cover state transitions, unsupported WebView support, failed candidate probes, stale candidates, disconnect, and no auto-connect.