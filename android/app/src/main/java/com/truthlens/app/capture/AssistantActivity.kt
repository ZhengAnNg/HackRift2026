
package com.truthlens.app.ui

import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.truthlens.app.api.ApiClient
import com.truthlens.app.api.VerifyOutcome
import com.truthlens.app.capture.PendingScreenshot

class AssistantActivity : ComponentActivity() {

    private var screenshot: Bitmap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        screenshot = PendingScreenshot.take()

        setContent {
            MaterialTheme {
                Surface {
                    val image = screenshot

                    if (image == null) {
                        Text("No screenshot is available. Please try again.")
                    } else {
                        AssistantPanel(
                            verify = { question, language ->
                                ApiClient.verify(image, question, language)
                            },
                            onClose = {
                                finish()
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        screenshot?.recycle()
        screenshot = null
        super.onDestroy()
    }
}
