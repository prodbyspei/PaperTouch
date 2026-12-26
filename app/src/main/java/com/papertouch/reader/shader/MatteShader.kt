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
    uniform float scrollOffset;     // Dikey kaydırma miktarı (piksel)
    uniform float zoom;             // PDF yakınlaştırma oranı (1.0 = normal)
    uniform float2 panOffset;       // PDF kaydırma ofseti (x, y)
    uniform float matteIntensity;   // 0.0 = Parlak, 1.0 = Tam Mat
    uniform float paperWarmth;      // 0.0 = Serin Mat Ekran, 1.0 = Sıcak Kitap Kağıdı
    uniform float grainStrength;    // 0.0 = Pürüzsüz, 1.0 = Belirgin Mat Doku
    uniform float inkSoftness;      // 0.0 = Keskin Siyah, 1.0 = Yumuşak Mat Mürekkep

    float hash(float2 p) {
        float3 p3 = fract(float3(p.xyx) * 0.1031);
        p3 += dot(p3, p3.yzx + 33.33);
        return fract((p3.x + p3.y) * p3.z);
    }

    float valueNoise(float2 p) {
        float2 i = floor(p);
        float2 f = fract(p);
        float2 u = f * f * (3.0 - 2.0 * f);

        float a = hash(i);
        float b = hash(i + float2(1.0, 0.0));
        float c = hash(i + float2(0.0, 1.0));
        float d = hash(i + float2(1.0, 1.0));

        return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
    }

    // Yazıyla birlikte kayan ve yakınlaşan 3 katmanlı fiziksel kağıt yükseklik haritası
    float paperHeight(float2 p) {
        float pulp = valueNoise(p * 0.028) * 0.45;
        float medium = valueNoise(p * 0.11) * 0.30;
        float fiberH = valueNoise(float2(p.x * 0.09, p.y * 0.42)) * 0.15;
        float fiberV = valueNoise(float2(p.x * 0.42, p.y * 0.09)) * 0.10;
        return pulp + medium + fiberH + fiberV;
    }

    half4 main(float2 fragCoord) {
        half4 original = composable.eval(fragCoord);
        if (matteIntensity <= 0.001) {
            return original;
        }

        // Kağıt koordinatı: Hem metin kaydırmasına hem PDF zoom/pan hareketine birebir kilitli
        float2 center = resolution * 0.5;
        float safeZoom = max(zoom, 0.01);
        float2 contentCoord = (fragCoord - center - panOffset) / safeZoom + center;
        float2 paperCoord = contentCoord + float2(0.0, scrollOffset);

        // ==================== 1. MÜREKKEP EMİLİMİ (INK BLEED) ====================
        float3 centerCol = float3(original.rgb);
        float3 col = centerCol;
        float bleed = mix(0.0, 1.15, inkSoftness);

        if (bleed > 0.05) {
            float3 n1 = float3(composable.eval(fragCoord + float2(bleed, 0.0)).rgb);
            float3 n2 = float3(composable.eval(fragCoord - float2(bleed, 0.0)).rgb);
            float3 n3 = float3(composable.eval(fragCoord + float2(0.0, bleed)).rgb);
            float3 n4 = float3(composable.eval(fragCoord - float2(0.0, bleed)).rgb);
            float3 softCol = (centerCol * 3.0 + n1 + n2 + n3 + n4) / 7.0;
            float inkMask = 1.0 - dot(centerCol, float3(0.299, 0.587, 0.114));
            col = mix(centerCol, softCol, clamp(inkMask * 0.75 + 0.1, 0.0, 0.85) * inkSoftness);
        }

        // ==================== 2. MAT EKRAN RENK & KONTRAST FİZİĞİ ====================
        float luma = dot(col, float3(0.299, 0.587, 0.114));
        col = mix(col, float3(luma), 0.18);

        col = pow(clamp(col, 0.0, 1.0), float3(0.92));
        float blackFloor = mix(0.09, 0.21, inkSoftness);
        float whiteCeil = mix(0.91, 0.84, paperWarmth * 0.4 + 0.25);
        col = mix(float3(blackFloor), float3(whiteCeil), col);

        // ==================== 3. KAYAN & YAKINLAŞAN 3D KAĞIT KABARTMASI ====================
        float hC = paperHeight(paperCoord);
        float hR = paperHeight(paperCoord + float2(2.2, 0.0));
        float hD = paperHeight(paperCoord + float2(0.0, 2.2));

        float bump = mix(0.5, 4.2, grainStrength);
        float3 normal = normalize(float3((hC - hR) * bump, (hC - hD) * bump, 1.0));
        float3 lightDir = normalize(float3(-0.32, -0.45, 0.83));
        float diffuse = clamp(dot(normal, lightDir), 0.72, 1.18);

        float paperMod = (hC - 0.5) * 0.12 * grainStrength;
        col += float3(paperMod * mix(0.55, 1.0, luma));

        float speck = hash(floor(paperCoord * 0.45));
        if (speck > 0.996) {
            col -= float3(0.065 * grainStrength);
        }

        // ==================== 4. SABİT MAT EKRAN (NANO-TEXTURE) KATMANI ====================
        // Bu katman ekrana sabittir: gerçek mat ekran koruyucu / buzlu cam hissi verir
        float frostedFine = (hash(fragCoord) - 0.5) * 0.055 * grainStrength;
        float frostedMicro = (hash(floor(fragCoord * 0.5)) - 0.5) * 0.035 * grainStrength;
        col += float3(frostedFine + frostedMicro);

        // ==================== 5. KAĞIT TONU VE MAT IŞIK DAĞILIMI ====================
        float3 coolMatte = float3(0.92, 0.93, 0.91);
        float3 warmPaper = float3(0.97, 0.915, 0.815);
        col *= mix(coolMatte, warmPaper, paperWarmth);
        col *= mix(1.0, diffuse, 0.65 * grainStrength + 0.15);

        float2 uv = fragCoord / max(resolution, float2(1.0, 1.0));
        float spineShadow = 1.0 - (1.0 - smoothstep(0.0, 0.08, uv.x)) * 0.06;
        float matteFalloff = 1.0 - distance(uv, float2(0.42, 0.35)) * 0.08;
        col *= spineShadow * matteFalloff;

        float3 finalColor = mix(centerCol, clamp(col, 0.0, 1.0), matteIntensity);
        return half4(finalColor, original.a);
    }
"""

data class MatteEngineState(
    val isMatteMode: Boolean = true,
    val paperWarmth: Float = 0.55f,
    val grainStrength: Float = 0.50f,
    val inkSoftness: Float = 0.65f,
    val ambientSyncEnabled: Boolean = true,
    val eInkRefreshEnabled: Boolean = true,
    val realisticPaperScroll: Boolean = true
)

@Composable
fun Modifier.mattePaperEffect(
    intensity: Float,
    paperWarmth: Float,
    grainStrength: Float,
    inkSoftness: Float,
    widthPx: Float,
    heightPx: Float,
    scrollOffset: Float = 0f,
    zoom: Float = 1f,
    panX: Float = 0f,
    panY: Float = 0f
): Modifier {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val shader = remember { RuntimeShader(MATTE_PAPER_AGSL) }
        return this.graphicsLayer {
            if (widthPx > 0f && heightPx > 0f && intensity > 0.001f) {
                shader.setFloatUniform("resolution", widthPx, heightPx)
                shader.setFloatUniform("scrollOffset", scrollOffset)
                shader.setFloatUniform("zoom", zoom)
                shader.setFloatUniform("panOffset", panX, panY)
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
        return this.drawWithContent {
            drawContent()
            if (intensity > 0.001f) {
                val warmTint = Color(
                    red = 0.94f,
                    green = 0.91f - (paperWarmth * 0.05f),
                    blue = 0.87f - (paperWarmth * 0.14f),
                    alpha = intensity * 0.25f
                )
                drawRect(color = warmTint)
            }
        }
    }
}
