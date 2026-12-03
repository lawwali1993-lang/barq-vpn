package com.ali.barq.core;

import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.Base64;

/** Minimal X25519 (RFC 7748) used to create WireGuard key pairs for WARP. One-off use, so BigInteger is fast enough. */
public final class X25519 {
    private static final BigInteger P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
    private static final BigInteger A24 = BigInteger.valueOf(121665);

    private X25519() {}

    /** Returns {privateKeyBase64, publicKeyBase64}. */
    public static String[] generateKeyPair() {
        byte[] priv = new byte[32];
        new SecureRandom().nextBytes(priv);
        clamp(priv);
        byte[] base = new byte[32];
        base[0] = 9;
        byte[] pub = scalarMult(priv, base);
        Base64.Encoder enc = Base64.getEncoder();
        return new String[]{enc.encodeToString(priv), enc.encodeToString(pub)};
    }

    public static String publicKeyOf(String privateKeyBase64) {
        byte[] priv = Base64.getDecoder().decode(privateKeyBase64);
        byte[] base = new byte[32];
        base[0] = 9;
        return Base64.getEncoder().encodeToString(scalarMult(priv, base));
    }

    static void clamp(byte[] k) {
        k[0] &= (byte) 248;
        k[31] &= (byte) 127;
        k[31] |= (byte) 64;
    }

    private static BigInteger decodeLE(byte[] b, boolean maskTop) {
        byte[] be = new byte[33];
        for (int i = 0; i < 32; i++) be[32 - i] = b[i];
        if (maskTop) be[1] &= 0x7f;
        return new BigInteger(be);
    }

    private static byte[] encodeLE(BigInteger x) {
        byte[] be = x.toByteArray();
        byte[] out = new byte[32];
        for (int i = 0; i < 32 && i < be.length; i++) out[i] = be[be.length - 1 - i];
        return out;
    }

    public static byte[] scalarMult(byte[] scalar, byte[] uBytes) {
        byte[] k = scalar.clone();
        clamp(k);
        BigInteger kk = decodeLE(k, false);
        BigInteger x1 = decodeLE(uBytes, true).mod(P);
        BigInteger x2 = BigInteger.ONE, z2 = BigInteger.ZERO, x3 = x1, z3 = BigInteger.ONE;
        int swap = 0;
        for (int t = 254; t >= 0; t--) {
            int kt = kk.testBit(t) ? 1 : 0;
            swap ^= kt;
            if (swap == 1) {
                BigInteger tx = x2; x2 = x3; x3 = tx;
                BigInteger tz = z2; z2 = z3; z3 = tz;
            }
            swap = kt;
            BigInteger a = x2.add(z2).mod(P);
            BigInteger aa = a.multiply(a).mod(P);
            BigInteger b = x2.subtract(z2).mod(P);
            BigInteger bb = b.multiply(b).mod(P);
            BigInteger e = aa.subtract(bb).mod(P);
            BigInteger c = x3.add(z3).mod(P);
            BigInteger d = x3.subtract(z3).mod(P);
            BigInteger da = d.multiply(a).mod(P);
            BigInteger cb = c.multiply(b).mod(P);
            BigInteger s1 = da.add(cb).mod(P);
            x3 = s1.multiply(s1).mod(P);
            BigInteger s2 = da.subtract(cb).mod(P);
            z3 = x1.multiply(s2.multiply(s2)).mod(P);
            x2 = aa.multiply(bb).mod(P);
            z2 = e.multiply(aa.add(A24.multiply(e))).mod(P);
        }
        if (swap == 1) {
            BigInteger tx = x2; x2 = x3; x3 = tx;
            BigInteger tz = z2; z2 = z3; z3 = tz;
        }
        BigInteger result = x2.multiply(z2.modPow(P.subtract(BigInteger.valueOf(2)), P)).mod(P);
        return encodeLE(result);
    }
}
