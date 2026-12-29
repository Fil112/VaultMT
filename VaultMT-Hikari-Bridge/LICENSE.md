# VaultMT-Hikari-Bridge License

Copyright (c) 2026 MT Studio.

This program is free software: you can redistribute it and/or modify it under
the terms of the **GNU Affero General Public License** as published by the Free
Software Foundation, **version 3 of the License only** (`SPDX: AGPL-3.0-only`).

This program is distributed in the hope that it will be useful, but WITHOUT ANY
WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.

The full official text of the GNU Affero General Public License v3.0 is
included in [AGPL-3.0.txt](AGPL-3.0.txt) and is also available at
<https://www.gnu.org/licenses/agpl-3.0.html>.

---

## Additional Terms under AGPLv3 Sections 7(c) and 7(e)

- **Origin & Derivative Works (Section 7(c)):** Any modified version of this
  software distributed publicly must clearly state that it is a derivative work
  and not an official product of MT Studio.
- **Branding & Trademark Protection (Section 7(e)):** The names `"MT Studio"`,
  the `"MT"` brand prefix, and associated logos/trademarks are the exclusive
  property of MT Studio. This license does not grant permission to use them in
  a way that implies official endorsement or for promotional purposes without
  explicit written permission.

---

## Separate Works & Interoperability

`VaultMT-Hikari-Bridge` does **not** bundle or shade `VaultMT` or
`QuickShop-Hikari` (both are declared as `provided` runtime dependencies):

- **`VaultMT-Hikari-Bridge`** itself is licensed strictly under **`AGPL-3.0-only`**.
- **`VaultMT`** is loaded separately at runtime and remains licensed under the
  [MT Software License Agreement](../VaultMT/LICENSE.md), which expressly
  grants an API Linking & Interoperability Exception (Section 12) for
  independent plugins and adapters, including this bridge.
- **`QuickShop-Hikari`** is loaded separately at runtime and is licensed under
  GNU AGPL v3.
