# Releasing Cheetah

Android only installs an update when it has the same package name (`org.opensense.app`), a higher
`versionCode`, and **the same signing key** as the copy on the phone. Anything else makes people
uninstall first and lose their records, so none of the three may be broken.

## The key

Every version since 0.6.0 is signed with the key in `~/.android/debug.keystore` on the owner's PC
(certificate SHA-256 `7639aac9af6efca327497b034b41c03b8b21bdcadee3c087e67f679f1e600017`). Android's
tools made it, but it is the release key now.

- **Keep two copies of that file in safe places, and never publish it.** If it is lost, nobody can
  update again. Its password is the well-known default, so whoever has the file can sign as Cheetah.
- Do not simply switch to a new key. If one is ever wanted, `apksigner rotate` can prove the change
  to phones with Android 9 and newer; try that on a phone with the released version first.
- A build from another PC or from GitHub's checks has another key and is not an update.

## Every release

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`, and update `PROGRESS.md`.
2. Run the checks: `gradlew :core:test :car3d:testDebugUnitTest :app:testDebugUnitTest :app:lintRelease :app:assembleRelease`.
3. Copy `app/build/outputs/apk/release/Cheetah-release.apk` to `Cheetah.apk`, and check its key and
   number: `apksigner verify --print-certs Cheetah.apk` and `aapt2 dump badging Cheetah.apk`.
4. Install it over the released version on a phone, and try it in the parked car.
5. Merge to `main`, then `gh release create v1.0.0 Cheetah.apk Cheetah.apk.sha256`. The file name
   must stay the same. Not a pre-release: the download link skips those.

`.github/workflows/release.yml` can do steps 2, 3 and 5 when started by hand on a version tag. It
needs four secrets under GitHub → Settings → Secrets and variables → Actions: `XUV_KEYSTORE_BASE64`
(the key file as Base64 text), `XUV_KEYSTORE_PASSWORD`, `XUV_KEY_ALIAS` and `XUV_KEY_PASSWORD`. It
refuses any other key than the one above.

## The download link

The file name never changes, so this always gives the newest release:

`https://github.com/Marshmellow31/Cheetah/releases/latest/download/Cheetah.apk`

Version, date, size and download count come from
`https://api.github.com/repos/Marshmellow31/Cheetah/releases/latest`.

```html
<a id="xuv" href="https://github.com/Marshmellow31/Cheetah/releases/latest/download/Cheetah.apk">Download Cheetah for Android</a>
<script>
  // The link works without this; it only adds the version and the size.
  fetch("https://api.github.com/repos/Marshmellow31/Cheetah/releases/latest")
    .then(r => r.ok ? r.json() : Promise.reject())
    .then(release => {
      const apk = release.assets.find(a => a.name === "Cheetah.apk");
      if (apk) document.getElementById("xuv").textContent =
        `Download Cheetah ${release.tag_name.slice(1)} (${(apk.size / 1048576).toFixed(1)} MB)`;
    }).catch(() => {});
</script>
```

Tell visitors: Android 8 or newer, allow installs from the browser when asked, and which cars
work (see [compatibility.md](compatibility.md)).
