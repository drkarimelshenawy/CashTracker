package com.cashtracker.app

import java.io.*
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object BackupCrypto {
    private val magic = "CTBACK01".toByteArray(Charsets.US_ASCII)
    private fun cipher(mode: Int, password: String, salt: ByteArray, nonce: ByteArray): Cipher {
        require(password.length >= 8)
        val spec = PBEKeySpec(password.toCharArray(),salt,310000,256)
        val key = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
        return try { Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode,SecretKeySpec(key,"AES"),GCMParameterSpec(128,nonce))
            updateAAD(magic)
        } } finally { key.fill(0) }
    }
    fun encrypt(input: InputStream, output: OutputStream, password: String) {
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val nonce = ByteArray(12).also { random.nextBytes(it) }
        output.write(magic); output.write(salt); output.write(nonce)
        transform(input,output,cipher(Cipher.ENCRYPT_MODE,password,salt,nonce))
    }
    fun decrypt(input: InputStream, output: OutputStream, password: String) {
        val data = DataInputStream(input)
        val header = ByteArray(8).also { data.readFully(it) }
        require(header.contentEquals(magic))
        val salt = ByteArray(16).also { data.readFully(it) }
        val nonce = ByteArray(12).also { data.readFully(it) }
        transform(data,output,cipher(Cipher.DECRYPT_MODE,password,salt,nonce))
    }
    private fun transform(input: InputStream, output: OutputStream, cipher: Cipher) {
        val buffer = ByteArray(65536)
        var total = 0L
        while(true) {
            val n = input.read(buffer)
            if(n < 0) break
            total += n
            require(total <= 540L*1024*1024)
            cipher.update(buffer,0,n)?.let { output.write(it) }
        }
        output.write(cipher.doFinal())
        output.flush()
    }
}
