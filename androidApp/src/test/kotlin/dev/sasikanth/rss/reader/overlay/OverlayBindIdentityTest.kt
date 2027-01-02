/*
 * Copyright 2026 Sasikanth Miriyampalli
 *
 * Licensed under the GPL, Version 3.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.gnu.org/licenses/gpl-3.0.en.html
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.sasikanth.rss.reader.overlay

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OverlayBindIdentityTest {

  @Test
  fun acceptsUidBoundPackageAndSupportedProtocol() {
    assertEquals(
      OverlayBindIdentity(
        callerUid = 10001,
        hostPackage = "app.lawnchair",
        serverVersion = 7,
        clientVersion = 3,
      ),
      OverlayBindIdentity.fromValues("app", 10001, 10001, "app.lawnchair", "7", "3"),
    )
  }

  @Test
  fun rejectsCallerUidMismatchAndUnsupportedProtocol() {
    assertNull(OverlayBindIdentity.fromValues("app", 10002, 10001, "app.lawnchair", "7", "3"))
    assertNull(OverlayBindIdentity.fromValues("app", 10001, 10001, "app.lawnchair", "8", "3"))
    assertNull(OverlayBindIdentity.fromValues("app", 10001, 10001, "app.lawnchair", "7", "0"))
  }
}
