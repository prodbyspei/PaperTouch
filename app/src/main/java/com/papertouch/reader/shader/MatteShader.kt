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
    uniform float paperWarmth;      // 0.0 = Soğuk Gün Işığı Kağıdı, 1.0 = Sıcak Roman Kağıdı
    uniform float grainStrength;    // 0.0 = Pürüzsüz, 1.0 = Belirgin 3D Kağıt Dokusu
    uniform float inkSoftness;      // 0.0 = Keskin Siyah, 1.0 = Kağıda Emilen Mat Mürekkep

    // Yüksek kaliteli prosedürel hash
    float hash(float2 p) {
        float3 p3 = fract(float3(p.xyx) * 0.1031);
        p3 += dot(p3, p3.yzx + 33.33);
        return fract((p3.x + p3.y) * p3.z);
    }

    // Yumuşak enterpolasyonlu 2D Value Noise (Organik kağıt hamuru için)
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

    // 3 Katmanlı Kağıt Yüzeyi Yükseklik Haritası (Height Map)
    float paperHeight(float2 p) {
        // 1. Katman: Geniş kağıt hamuru dalgalanması (pulp)
        float pulp = valueNoise(p * 0.045) * 0.50;
        // 2. Katman: Orta ölçekli preslenmiş kağıt dokusu
        float weave = valueNoise(p * 0.22) * 0.30;
        // 3. Katman: Yatay/dikey sıkıştırılmış selüloz lifleri
        float fiberH = valueNoise(float2(p.x * 0.18, p.y * 0.85)) * 0.12;
        float fiberV = valueNoise(float2(p.x * 0.85, p.y * 0.18)) * 0.08;
        return pulp + weave + fiberH + fiberV;
    }

    half4 main(float2 fragCoord) {
        half4 original = composable.eval(fragCoord);
        if (matteIntensity <= 0.001) {
            return original;
        }

        // ==================== 1. MÜREKKEP EMİLİMİ (MICRO INK BLEED) ====================
        // Komşu pikselleri okuyarak dijital harf keskinliğini kırar, kağıda emilmiş gibi yapar
        float bleedRadius = mix(0.0, 0.85, inkSoftness);
        float3 centerCol = float3(original.rgb);
        float3 col = centerCol;

        if (bleedRadius > 0.05) {
            float3 n1 = float3(composable.eval(fragCoord + float2(bleedRadius, 0.0)).rgb);
            float3 n2 = float3(composable.eval(fragCoord - float2(bleedRadius, 0.0)).rgb);
            float3 n3 = float3(composable.eval(fragCoord + float2(0.0, bleedRadius)).rgb);
            float3 n4 = float3(composable.eval(fragCoord - float2(0.0, bleedRadius)).rgb);
            float3 diffused = (centerCol * 4.0 + n1 + n2 + n3 + n4) / 8.0;
            // Sadece koyu mürekkep kenarlarında hafif emilim uygula
            float inkMask = 1.0 - dot(centerCol, float3(0.299, 0.587, 0.114));
            col = mix(centerCol, diffused, clamp(inkMask * 0.65 + 0.15, 0.0, 0.75) * inkSoftness);
        }

        // ==================== 2. 3D MİKRO KABARTMA VE IŞIK (NORMAL MAPPING) ====================
        float hC = paperHeight(fragCoord);
        float hR = paperHeight(fragCoord + float2(1.5, 0.0));
        float hD = paperHeight(fragCoord + float2(0.0, 1.5));

        // Yüzey normalini hesapla
        float bumpScale = mix(0.2, 2.4, grainStrength);
        float3 normal = normalize(float3((hC - hR) * bumpScale, (hC - hD) * bumpScale, 1.0));

        // Üst-sol okuma lambası açısı (gerçek kitap okuma ışığı)
        float3 lightDir = normalize(float3(-0.35, -0.45, 0.82));
        float diffuse = clamp(dot(normal, lightDir), 0.78, 1.15);

        // Çok ince mikro gren + nadir doğal kağıt lifi noktacıkları
        float microGrain = (hash(fragCoord) - 0.5) * 0.04 * grainStrength;
        float speckVal = hash(floor(fragCoord * 0.65));
        float organicSpeck = speckVal > 0.9965 ? -0.055 * grainStrength : 0.0;

        // ==================== 3. GERÇEK KAĞIT KONTRAST VE MÜREKKEP FİZİĞİ ====================
        float luma = dot(col, float3(0.299, 0.587, 0.114));
        float blackFloor = mix(0.06, 0.17, inkSoftness);
        float whiteCeil = mix(0.94, 0.88, paperWarmth * 0.5 + 0.2);
        col = mix(float3(blackFloor), float3(whiteCeil), col);

        // Kağıt liflerinin mürekkebin içinden çok hafifçe görünmesi (translucent ink)
        float paperMod = (hC - 0.5) * 0.085 * grainStrength;
        col += float3(paperMod * mix(0.65, 1.0, luma));

        // ==================== 4. DOĞAL KAĞIT RENK TONU (ENZO / HOLMEN KİTAP KAĞIDI) ====================
        float3 coolPaper = float3(0.94, 0.945, 0.925);
        float3 warmPaper = float3(0.975, 0.925, 0.825);
        float3 paperTint = mix(coolPaper, warmPaper, paperWarmth);
        col *= paperTint;

        // 3D ışık kabartmasını ve mikro dokuyu uygula
        col *= mix(1.0, diffuse, 0.55 * grainStrength + 0.15);
        col += float3(microGrain + organicSpeck);

        // ==================== 5. KİTAP SAYFASI IŞIK DÜŞÜŞÜ VE CİLT GÖLGESİ ====================
        float2 uv = fragCoord / max(resolution, float2(1.0, 1.0));
        // Sol kenarda çok hafif kitap cildi (gutter) gölgesi
        float spineShadow = 1.0 - (1.0 - smoothstep(0.0, 0.09, uv.x)) * 0.055;
        // Sayfanın alt-sağ köşesine doğru doğal ışık azalması
        float pageFalloff = 1.0 - distance(uv, float2(0.38, 0.32)) * 0.065;
        col *= spineShadow * pageFalloff;

        float3 finalColor = mix(centerCol, clamp(col, 0.0, 1.0), matteIntensity);
        return half4(finalColor, original.a);
    }
"""

data class MatteEngineState(
    val isMatteMode: Boolean = true,
    val paperWarmth: Float = 0.62f,
    val grainStrength: Float = 0.72f,
    val inkSoftness: Float = 0.60f,
    val ambientSyncEnabled: Boolean = true,
    val eInkRefreshEnabled: Boolean = true
)

/**
 * Android 13+ cihazlarda tam GPU AGSL 3D Kağıt Shader'ı uygular.
 * Android 12 ve altı cihazlarda otomatik uyumluluk katmanı kullanır.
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
