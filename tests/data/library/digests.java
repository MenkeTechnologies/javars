import java.security.*;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
public class T { public static void main(String[] a) throws Exception { MessageDigest md = MessageDigest.getInstance("SHA-256"); byte[] h = md.digest("abc".getBytes(StandardCharsets.UTF_8)); StringBuilder sb = new StringBuilder(); for (byte b : h) sb.append(String.format("%02x", b)); System.out.println(sb); System.out.println(new BigInteger(1, MessageDigest.getInstance("MD5").digest("abc".getBytes())).toString(16)); try { MessageDigest.getInstance("zz"); } catch (NoSuchAlgorithmException e) { System.out.println(e.getMessage()); } } }
