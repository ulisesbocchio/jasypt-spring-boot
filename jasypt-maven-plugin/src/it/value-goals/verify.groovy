import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

def lines = new File(basedir, 'build.log').readLines()

assert lines.any { it ==~ /ENC\([A-Za-z0-9+\/=]+\)/ }
assert lines.contains('pinned settings (value)')

def encrypted = lines.findAll { it ==~ /ENC\([A-Za-z0-9+\/=]+\)/ }
assert encrypted.size() == 2

// 7.0 default password format: "JSB\x02" (4) | iterations (4, BE) | salt (16) | iv (12) | ciphertext + 16B GCM tag
def bytes = Base64.decoder.decode(encrypted.last().substring(4, encrypted.last().length() - 1))
assert bytes[0] == (byte) 'J' && bytes[1] == (byte) 'S' && bytes[2] == (byte) 'B' && bytes[3] == (byte) 2
int iterations = ByteBuffer.wrap(bytes, 4, 4).getInt()
assert iterations == 600_000
byte[] header = Arrays.copyOfRange(bytes, 0, 24)
byte[] salt = Arrays.copyOfRange(bytes, 8, 24)
byte[] iv = Arrays.copyOfRange(bytes, 24, 36)
byte[] body = Arrays.copyOfRange(bytes, 36, bytes.length)

def skf = SecretKeyFactory.getInstance('PBKDF2WithHmacSHA256')
def rawKey = skf.generateSecret(new PBEKeySpec('it-password'.toCharArray(), salt, iterations, 256)).encoded
def cipher = Cipher.getInstance('AES/GCM/NoPadding')
cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(rawKey, 'AES'), new GCMParameterSpec(128, iv))
cipher.updateAAD(header)
assert new String(cipher.doFinal(body), 'UTF-8') == 'aaa)bbb'
