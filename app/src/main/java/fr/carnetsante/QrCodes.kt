package fr.carnetsante

import android.graphics.Bitmap
import android.graphics.Color
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

/**
 * The key that signs the SMART Health Cards this phone shows: EC P-256 in the Android Keystore, never exported, made
 * the first time a card is shown. It proves only that two cards come from the same phone, not who the person is.
 */
object HealthCardKey {
    private const val ALIAS = "smart-health-card"
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun entry(): Pair<PrivateKey, ECPublicKey> {
        val ks = store()
        if (!ks.containsAlias(ALIAS)) KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
            initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1")).setDigests(KeyProperties.DIGEST_SHA256).build())
        }.generateKeyPair()
        val private = ks.getKey(ALIAS, null) as PrivateKey
        return private to (ks.getCertificate(ALIAS).publicKey as ECPublicKey)
    }

    fun publicKey(): ECPublicKey = entry().second

    /** DER ECDSA signature of [bytes] (SHA-256). */
    fun sign(bytes: ByteArray): ByteArray = Signature.getInstance("SHA256withECDSA").run { initSign(entry().first); update(bytes); sign() }
}

/** QR codes drawn and read with ZXing core, on the phone only. */
object QrCodes {
    /**
     * The modules of [text], one pixel each, with the 4-module quiet zone. Error correction L, as SMART Health Card
     * issuers do; QR_COMPACT lets the `shc:/` prefix go in byte mode and the digits in numeric mode.
     */
    fun encode(text: String): Bitmap {
        val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L, EncodeHintType.MARGIN to 4, EncodeHintType.QR_COMPACT to true)
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        val pixels = IntArray(matrix.width * matrix.height) { i -> if (matrix.get(i % matrix.width, i / matrix.width)) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    }

    private val hints = mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true, DecodeHintType.CHARACTER_SET to "UTF-8")

    /** The text of the QR code in [source], or null when none is found. */
    fun decode(source: LuminanceSource): String? = try {
        // The two-argument decode: the one-argument one resets the hints (QR only, TRY_HARDER, UTF-8).
        MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)), hints).text
    } catch (_: NotFoundException) { null } catch (_: Exception) { null }

    /** The text of a QR code in a picture, or null. */
    fun decode(bitmap: Bitmap): String? {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
        return decode(source) ?: decode(source.invert())
    }
}
