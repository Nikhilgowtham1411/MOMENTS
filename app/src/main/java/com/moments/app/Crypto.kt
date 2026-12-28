package com.moments.app

import android.content.Context
import android.util.Base64
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * End to end encryption for chat: each phone keeps its own secret key (never sent anywhere), the server only
 * passes the public halves around. ECDH on P-256, then AES-256-GCM.
 */
object Crypto {
    private fun keys(ctx: Context) = ctx.getSharedPreferences("keys", Context.MODE_PRIVATE)
    fun text(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)
    fun bytes(s: String): ByteArray = runCatching { Base64.decode(s, Base64.NO_WRAP) }.getOrDefault(ByteArray(0))

    /** This account's public key on this phone, made the first time it is asked for. */
    @Synchronized
    fun publicKey(ctx: Context, me: Long): String {
        val p = keys(ctx)
        p.getString("pub_$me", null)?.let { return it }
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val pub = text(pair.public.encoded)
        p.edit().putString("pub_$me", pub).putString("priv_$me", text(pair.private.encoded)).commit()
        return pub
    }

    fun peer(ctx: Context, id: Long) = keys(ctx).getString("peer_$id", "")!!
    fun keepPeer(ctx: Context, id: Long, pub: String) { keys(ctx).edit().putString("peer_$id", pub).apply() }

    private fun shared(ctx: Context, me: Long, theirs: String): SecretKeySpec {
        publicKey(ctx, me)
        val factory = KeyFactory.getInstance("EC")
        val mine = factory.generatePrivate(PKCS8EncodedKeySpec(bytes(keys(ctx).getString("priv_$me", "")!!)))
        val agree = KeyAgreement.getInstance("ECDH")
        agree.init(mine)
        agree.doPhase(factory.generatePublic(X509EncodedKeySpec(bytes(theirs))), true)
        return SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(agree.generateSecret()), "AES")
    }

    fun seal(ctx: Context, me: Long, theirs: String, data: ByteArray): ByteArray {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, shared(ctx, me, theirs), GCMParameterSpec(128, iv))
        return iv + c.doFinal(data)
    }

    fun open(ctx: Context, me: Long, theirs: String, data: ByteArray): ByteArray? = runCatching {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, shared(ctx, me, theirs), GCMParameterSpec(128, data, 0, 12))
        c.doFinal(data, 12, data.size - 12)
    }.getOrNull()
}
