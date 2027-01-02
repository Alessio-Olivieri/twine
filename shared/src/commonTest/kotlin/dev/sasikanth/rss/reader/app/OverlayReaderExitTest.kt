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
package dev.sasikanth.rss.reader.app

import dev.sasikanth.rss.reader.reader.ReaderScreenArgs.FromScreen
import kotlin.test.Test
import kotlin.test.assertEquals

class OverlayReaderExitTest {

  @Test
  fun overlayUnreadReaderFinishesWhenHostHandlesExit() {
    var handlerCalls = 0
    var fallbackCalls = 0

    exitReader(
      fromScreen = FromScreen.UnreadWidget,
      finishOverlayReader = {
        handlerCalls++
        true
      },
      fallback = { fallbackCalls++ },
    )

    assertEquals(1, handlerCalls)
    assertEquals(0, fallbackCalls)
  }

  @Test
  fun regularWidgetReaderAndUnhandledOverlayPreserveNavigationFallback() {
    var fallbackCalls = 0
    var handlerCalls = 0

    exitReader(
      fromScreen = FromScreen.UnreadWidget,
      finishOverlayReader = {
        handlerCalls++
        false
      },
      fallback = { fallbackCalls++ },
    )
    exitReader(
      fromScreen = FromScreen.Home,
      finishOverlayReader = {
        handlerCalls++
        true
      },
      fallback = { fallbackCalls++ },
    )

    assertEquals(1, handlerCalls)
    assertEquals(2, fallbackCalls)
  }
}
