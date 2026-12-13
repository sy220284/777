# Third-party notices

777 retains the following third-party notices. Gradle dependencies carry their own licences.
See also the [font provenance](docs/legal/fonts/PROVENANCE.md), [Noto Sans SC source and licence](tools/fonts/README.md),
[creative skill sources](docs/skills/README.md) and the licences in the [MiniMax skill packages](app/src/main/assets/minimax-skills/).

## Feather

Earlier versions used Feather-derived glyphs. The [current Compose family](app/src/main/java/com/labteto/dshmobile/ui/components/FeatherIcons.kt)
uses V6.3 redraws and retains the FeatherIcons name for callers. The original notice follows.

- Project: https://feathericons.com
- Source: https://github.com/feathericons/feather
- Licence: MIT

```
MIT License

Copyright (c) 2013-2023 Cole Bemis

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```


## Bundled Node.js runtime

The Android Harness bundles the verified Node.js 26.x release from the official Termux
`termux-main` `nodejs` package. The exact version and SHA-256 of each dependency are
recorded in the APK manifests. The build verifies Termux's signed package index, checks
both Android ABIs use the same Node package version, and verifies each package SHA-256
before packaging. Node.js core is distributed under the MIT license and includes
additional notices for its bundled dependencies.

The APK also carries the runtime shared libraries required by that Termux Node build.
The [preparation script](tools/runtime/prepare-termux-node.sh) stages available package notices
in `assets/runtime/node/notices/` as described below.


## Bundled Python runtime

The Android Harness bundles Python from the official Termux `termux-main`
`python` package. See the [package version pin](tools/runtime/prepare-termux-python.sh).
The build verifies Termux's signed package index and every selected
runtime package SHA-256 before packaging.

Python is distributed under the Python Software Foundation License. The APK also carries
the native libraries required by the verified Termux Python dependency closure.
The build stages available package
notices in `assets/runtime/python/notices/` as described below.

The packaged standard library is relocated into the app-private runtime directory. The
Termux-specific default subprocess shell path is rewritten to Android `/system/bin/sh`
so Python `subprocess(..., shell=True)` does not depend on a Termux installation.


## Bundled Git runtime

The [Git preparation script](tools/runtime/prepare-termux-git.sh) pins the Termux Git package,
verifies the selected packages and writes the runtime version. For Git, Python and Node.js,
the packaging scripts copy available package copyright files from the aarch64 packages
to the corresponding runtime notices directories. Check the actual distribution for
the selected ABI rather than assuming every build contains the same notices.

## HDiffPatch

The in-app updater bundles the Android patch runtime from HDiffPatch 5.1.3. The build downloads
the published Android SDK archive, verifies its pinned SHA-256, and packages only the ABI required
by the app build.

- Project: https://github.com/sisong/HDiffPatch
- Version: 5.1.3
- Licence: MIT

```
MIT License

HDiffPatch
Copyright (c) 2012-2025 housisong

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
