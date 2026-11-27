package com.margin.home;

import java.math.BigInteger;
import java.security.MessageDigest;
import java.util.Arrays;

/**
 * 纯 Java Ed25519（RFC 8032），只为给和风天气签 JWT。
 *
 * 用 BigInteger 做曲线运算：一次签名几毫秒，每 10 分钟才签一次，够用。
 * 不依赖任何第三方库，Android 8.1 / Java 7 都能跑。
 */
public final class Ed25519 {

    private static final BigInteger P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
    private static final BigInteger L = BigInteger.ONE.shiftLeft(252)
            .add(new BigInteger("27742317777372353535851937790883648493"));
    private static final BigInteger D = computeD();
    private static final BigInteger D2 = D.shiftLeft(1).mod(P);
    private static final BigInteger GX = new BigInteger(
            "15112221349535400772501151409588531511454012693041857206046113283949847762202");
    private static final BigInteger GY = new BigInteger(
            "46316835694926478169428394003475163141307993866256225615783033603165251855960");
    private static final Point BASE = new Point(GX, GY, BigInteger.ONE, GX.multiply(GY).mod(P));

    private Ed25519() { }

    private static BigInteger computeD() {
        BigInteger num = BigInteger.valueOf(-121665).mod(P);
        BigInteger den = BigInteger.valueOf(121666).mod(P);
        return num.multiply(den.modInverse(P)).mod(P);
    }

    /** PKCS8 私钥（DER）里最后 32 字节就是 seed。 */
    public static byte[] seedFromPkcs8(byte[] der) {
        if (der == null || der.length < 32) return null;
        return Arrays.copyOfRange(der, der.length - 32, der.length);
    }

    /** seed → PKCS8 私钥 DER（Android/OpenSSL 都能读）。 */
    public static byte[] pkcs8FromSeed(byte[] seed) {
        byte[] der = new byte[16 + 32];
        // SEQUENCE(46) INT(0) SEQUENCE(OID 1.3.101.112) OCTET STRING(34) OCTET STRING(32)
        int i = 0;
        der[i++] = 0x30; der[i++] = 0x2e;
        der[i++] = 0x02; der[i++] = 0x01; der[i++] = 0x00;
        der[i++] = 0x30; der[i++] = 0x05;
        der[i++] = 0x06; der[i++] = 0x03; der[i++] = 0x2b; der[i++] = 0x65; der[i++] = 0x70;
        der[i++] = 0x04; der[i++] = 0x22;
        der[i++] = 0x04; der[i++] = 0x20;
        System.arraycopy(seed, 0, der, i, 32);
        return der;
    }

    /** seed → SPKI 公钥 DER。 */
    public static byte[] spkiFromSeed(byte[] seed) {
        byte[] pub = publicKey(seed);
        byte[] der = new byte[12 + 32];
        int i = 0;
        der[i++] = 0x30; der[i++] = 0x2a;
        der[i++] = 0x30; der[i++] = 0x05;
        der[i++] = 0x06; der[i++] = 0x03; der[i++] = 0x2b; der[i++] = 0x65; der[i++] = 0x70;
        der[i++] = 0x03; der[i++] = 0x21; der[i++] = 0x00;
        System.arraycopy(pub, 0, der, i, 32);
        return der;
    }

    /** 从 seed 推公钥（32 字节）。 */
    public static byte[] publicKey(byte[] seed) {
        BigInteger a = clampScalar(seed);
        Point aA = BASE.multiply(a);
        return aA.encode();
    }

    /** 对 msg 签名，返回 64 字节。 */
    public static byte[] sign(byte[] seed, byte[] msg) {
        byte[] h = sha512(seed);
        byte[] aBytes = Arrays.copyOfRange(h, 0, 32);
        aBytes[0] &= 248;
        aBytes[31] &= 127;
        aBytes[31] |= 64;
        BigInteger a = leToInt(aBytes);

        Point aA = BASE.multiply(a);
        byte[] aEnc = aA.encode();

        byte[] prefix = Arrays.copyOfRange(h, 32, 64);
        byte[] rHash = sha512(concat(prefix, msg));
        BigInteger r = leToInt(rHash).mod(L);

        Point rB = BASE.multiply(r);
        byte[] rEnc = rB.encode();

        byte[] kHash = sha512(concat(concat(rEnc, aEnc), msg));
        BigInteger k = leToInt(kHash).mod(L);

        BigInteger s = r.add(k.multiply(a)).mod(L);
        byte[] out = new byte[64];
        System.arraycopy(rEnc, 0, out, 0, 32);
        byte[] sEnc = toLe(s, 32);
        System.arraycopy(sEnc, 0, out, 32, 32);
        return out;
    }

    private static BigInteger clampScalar(byte[] seed) {
        byte[] h = sha512(seed);
        byte[] a = Arrays.copyOfRange(h, 0, 32);
        a[0] &= 248;
        a[31] &= 127;
        a[31] |= 64;
        return leToInt(a);
    }

    private static boolean[] bits(byte[] b) {
        boolean[] out = new boolean[b.length * 8];
        for (int i = 0; i < b.length; i++) {
            for (int j = 0; j < 8; j++) {
                out[i * 8 + j] = ((b[i] >> j) & 1) == 1;
            }
        }
        return out;
    }

    private static Point multiply(Point pt, BigInteger k) {
        Point q = new Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO);
        for (int i = 255; i >= 0; i--) {
            q = q.doublePoint();
            if (k.testBit(i)) q = q.add(pt);
        }
        return q;
    }

    private static byte[] sha512(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-512").digest(data);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static BigInteger leToInt(byte[] b) {
        byte[] rev = new byte[b.length];
        for (int i = 0; i < b.length; i++) rev[i] = b[b.length - 1 - i];
        return new BigInteger(1, rev);
    }

    private static byte[] toLe(BigInteger v, int len) {
        byte[] be = v.toByteArray();
        byte[] out = new byte[len];
        for (int i = 0; i < len; i++) {
            int idx = be.length - 1 - i;
            out[i] = idx >= 0 ? be[idx] : 0;
        }
        return out;
    }

    /** 扩展坐标点。 */
    private static final class Point {
        final BigInteger x, y, z, t;

        Point(BigInteger x, BigInteger y, BigInteger z, BigInteger t) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.t = t;
        }

        Point add(Point o) {
            BigInteger a = y.subtract(x).multiply(o.y.subtract(o.x)).mod(P);
            BigInteger b = y.add(x).multiply(o.y.add(o.x)).mod(P);
            BigInteger c = t.multiply(D2).multiply(o.t).mod(P);
            BigInteger d = z.multiply(o.z).shiftLeft(1).mod(P);
            BigInteger e = b.subtract(a).mod(P);
            BigInteger f = d.subtract(c).mod(P);
            BigInteger g = d.add(c).mod(P);
            BigInteger h = b.add(a).mod(P);
            return new Point(e.multiply(f).mod(P), g.multiply(h).mod(P),
                    f.multiply(g).mod(P), e.multiply(h).mod(P));
        }

        Point doublePoint() {
            BigInteger a = x.multiply(x).mod(P);
            BigInteger b = y.multiply(y).mod(P);
            BigInteger c = z.multiply(z).shiftLeft(1).mod(P);
            BigInteger h = a.add(b).mod(P);
            BigInteger xy = x.add(y).mod(P);
            BigInteger e = h.subtract(xy.multiply(xy)).mod(P);
            BigInteger g = a.subtract(b).mod(P);
            BigInteger f = c.add(g).mod(P);
            return new Point(e.multiply(f).mod(P), g.multiply(h).mod(P),
                    f.multiply(g).mod(P), e.multiply(h).mod(P));
        }

        Point multiply(BigInteger k) {
            return Ed25519.multiply(this, k);
        }

        /** RFC 8032 编码：y 的 255 位 + x 的最低位。 */
        byte[] encode() {
            BigInteger zi = z.modInverse(P);
            BigInteger xa = x.multiply(zi).mod(P);
            BigInteger ya = y.multiply(zi).mod(P);
            byte[] out = toLe(ya, 32);
            if (xa.testBit(0)) out[31] |= (byte) 0x80;
            return out;
        }
    }
}
