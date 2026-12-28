import java.security.KeyPairGenerator
import java.nio.charset.StandardCharsets
import java.util.Base64
import javax.crypto.Cipher

def generator = KeyPairGenerator.getInstance('RSA')
generator.initialize(2048)
def pair = generator.generateKeyPair()

def keysDir = new File(basedir, 'keys')
keysDir.mkdirs()
new File(keysDir, 'public.der').bytes = pair.public.encoded
new File(keysDir, 'private.der').bytes = pair.private.encoded

def cipher = Cipher.getInstance('RSA/ECB/PKCS1Padding')
cipher.init(Cipher.ENCRYPT_MODE, pair.public)
def oldCiphertext = Base64.encoder.encodeToString(cipher.doFinal('it-rsa-secret'.getBytes(StandardCharsets.UTF_8)))

def resourcesDir = new File(basedir, 'src/main/resources')
resourcesDir.mkdirs()
new File(resourcesDir, 'application.properties').setText("app.rsa.secret=ENC(${oldCiphertext})\n", 'UTF-8')
new File(basedir, 'old-ciphertext.txt').setText(oldCiphertext, 'UTF-8')
return true
