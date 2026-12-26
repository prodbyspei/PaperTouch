package com.papertouch.reader.shader

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import org.intellij.lang.annotations.Language

@Language("AGSL")
const val MATTE_PAPER_AGSL = """
    uniform shader composable;
    uniform float2 resolution;
    uniform float matteIntensity;   // 0.0 = Parlak (Standart), 1.0 = Tam Mat Kağıt
    uniform float paperWarmth;      // 0.0 = Soğuk Gün Işığı Kağıdı, 1.0 = Sıcak Kitap Kağıdı
    uniform float grainStrength;    // 0.0 = Pürüzsüz, 1.0 = Belirgin Kağıt Dokusu
    uniform float inkSoftness;      // 0.0 = Keskin Siyah, 1.0 = Yumuşak Mat Mürekkep

    // İki katmanlı prosedürel kağıt lifi / gren üreteci
    float hash12(float2 p) {
        float3 p3 = fract(float3(p.xyx) * 0.1031);
        p3 += dot(p3, p3.yzx + 33.33);
        return fract((p3.x + p3.y) * p3.z);
    }

    float paperFiberNoise(float2 coord) {
        float fineGrain = hash12(coord) - 0.5;
        float coarseFiber = hash12(floor(coord * 0.5)) - 0.5;
        return (fineGrain * 0.65 + coarseFiber * 0.35);
    }

    half4 main(float2 fragCoord) {
        half4 original = composable.eval(fragCoord);
        if (matteIntensity <= 0.001) {
            return original;
        }

        float3 col = float3(original.rgb);

        // 1. Dinamik Aralık ve Kontrast Sıkıştırma (OLED/LCD parlaklığını kırar)
        float blackFloor = mix(0.04, 0.16, inkSoftness);
        float whiteCeil = mix(0.95, 0.87, paperWarmth * 0.5 + 0.25);
        col = mix(float3(blackFloor), float3(whiteCeil), col);

        // 2. Doğal Kağıt Renk Tonu (Sıcak <-> Soğuk)
        float3 coolPaper = float3(0.93, 0.94, 0.92);
        float3 warmPaper = float3(0.97, 0.92, 0.82);
        float3 paperTint = mix(coolPaper, warmPaper, paperWarmth);
        col *= paperTint;

        // 3. Mikro Kağıt Dokusu (Harflere de hafifçe işleyerek mürekkep emilimi verir)
        float noise = paperFiberNoise(fragCoord);
        float grainAmount = mix(0.0, 0.065, grainStrength);
        col += float3(noise * grainAmount);

        // 4. Hafif Kenar Yumuşatma (Gerçek kitap sayfası odak hissi)
        float2 uv = fragCoord / max(resolution, float2(1.0, 1.0));
        float dist = distance(uv, float2(0.5, 0.5));
        float vignette = 1.0 - smoothstep(0.45, 0.95, dist) * 0.04;
        col *= vignette;

        float3 finalColor = mix(float3(original.rgb), clamp(col, 0.0, 1.0), matteIntensity);
        return half4(finalColor, original.a);
    }
"""

data class MatteEngineState(
    val isMatteMode: Boolean = true,
    val paperWarmth: Float = 0.62f,
    val grainStrength: Float = 0.55f,
    val inkSoftness: Float = 0.55f,
    val ambientSyncEnabled: Boolean = true,
    val eInkRefreshEnabled: Boolean = true
)

/**
 * Android 13+ cihazlarda tam GPU AGSL Shader uygular.
 * Android 12 ve altı cihazlarda otomatik olarak yumuşak mat renk katmanı fallback'i kullanır.
 */
@Composable
fun Modifier.mattePaperEffect(
    intensity: Float,
    paperWarmth: Float,
    grainStrength: Float,
    inkSoftness: Float,
    widthPx: Float,
    heightPx: Float
): Modifier {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val shader = remember { RuntimeShader(MATTE_PAPER_AGSL) }
        return this.graphicsLayer {
            if (widthPx > 0f && heightPx > 0f && intensity > 0.001f) {
                shader.setFloatUniform("resolution", widthPx, heightPx)
                shader.setFloatUniform("matteIntensity", intensity)
                shader.setFloatUniform("paperWarmth", paperWarmth)
                shader.setFloatUniform("grainStrength", grainStrength)
                shader.setFloatUniform("inkSoftness", inkSoftness)
                renderEffect = RenderEffect
                    .createRuntimeShaderEffect(shader, "composable")
                    .asComposeRenderEffect()
            } else {
                renderEffect = null
            }
        }
    } else {
        // Android 8 - 12 için güvenli görsel matlaştırma katmanı
        return this.drawWithContent {
            drawContent()
            if (intensity > 0.001f) {
                val warmTint = Color(
                    red = 0.95f,
                    green = 0.92f - (paperWarmth * 0.05f),
                    blue = 0.88f - (paperWarmth * 0.14f),
                    alpha = intensity * 0.22f
                )
                drawRect(color = warmTint)
            }
        }
    }
}
