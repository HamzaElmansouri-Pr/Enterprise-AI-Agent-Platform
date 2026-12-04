package com.elmacore.agentplatform.providers.infrastructure;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
/** Version 1: AES-256-GCM, random 96-bit nonce, tenant/provider-bound AAD. */
public final class ProviderKeyCipher {
    public record Sealed(byte[] nonce,byte[] ciphertext){@Override public String toString(){return "Sealed[redacted]";}}
    private final SecretKeySpec key;
    private final SecureRandom random=new SecureRandom();
    public ProviderKeyCipher(byte[] key){if(key.length!=32)throw new IllegalArgumentException("Invalid provider master key");this.key=new SecretKeySpec(key,"AES");}
    private byte[] aad(UUID tenant){return ("eaap:gemini:gemini-3.1-flash-lite:v1:"+tenant).getBytes(StandardCharsets.UTF_8);}
    public Sealed encrypt(UUID tenant,byte[] value){byte[] nonce=new byte[12];random.nextBytes(nonce);return new Sealed(nonce,crypt(Cipher.ENCRYPT_MODE,tenant,nonce,value));}
    public byte[] decrypt(UUID tenant,Sealed value){return crypt(Cipher.DECRYPT_MODE,tenant,value.nonce(),value.ciphertext());}
    private byte[] crypt(int mode,UUID tenant,byte[] nonce,byte[] value){try{if(nonce.length!=12)throw new GeneralSecurityException();var cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(mode,key,new GCMParameterSpec(128,nonce));cipher.updateAAD(aad(tenant));return cipher.doFinal(value);}catch(GeneralSecurityException e){throw new IllegalStateException("Provider credential unavailable");}}
}
