# 0011: Use Wi-Fi for local APK downloads

- **Status:** proposed
- **Date:** 2026-12-27

## Context

A Pixel Watch can load the index of a private F-Droid repository but fail to
transfer an APK from it. The default companion network may not reach the
local server; that is a suspected cause, not a confirmed network trace.
Public repositories should keep working on the default Wear OS network.
Android 17 also requires local-network permission, separately from transport.

## Decision

Recognize local repository addresses without resolving DNS: private and
link-local addresses, `.local` names and their supported F-Droid share links.
Request Nearby devices access when loading a recognized local repository on
Android 17 or later. For its APK downloads only, request a Wi-Fi network with
a 15-second acquisition timeout. Give the existing F-Droid downloader an
isolated Ktor/OkHttp engine whose sockets and DNS both use that network.
Release the engine and network request on success, failure or cancellation.
If Wi-Fi is unavailable, show a specific error rather than falling back to
the companion network. Keep all signed-index and APK verification unchanged.

## Alternatives

- Keep the default network: local transfers can fail even after the index loads.
- Bind the entire process to Wi-Fi: unrelated refreshes, icons and public
  downloads would also change network, including concurrent requests.
- Require Wi-Fi for every download: public repositories unnecessarily lose
  the normal Bluetooth or cellular path.
- Relax cleartext rules globally: transport selection and Android's HTTPS
  policy are separate; an HTTP-only development server needs a scoped exception.

## Consequences

- Local APK downloads can acquire Wi-Fi independently of their index requests.
- The network permission prompt is limited to recognizable local addresses;
  public DNS names resolving to private addresses cannot be recognized without DNS.
- Two explicit HTTP-engine dependencies match the versions already used by the
  F-Droid downloader. The isolated engine adds lifecycle handling and tests.
- The user confirmed the release build worked on a Pixel Watch 2. Cold Wi-Fi
  acquisition and other watch models still need independent device testing.
