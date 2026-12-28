import java.nio.charset.StandardCharsets
import java.util.Base64

def log = new File(basedir, 'build.log').text
def oldCiphertext = new File(basedir, 'old-ciphertext.txt').getText('UTF-8').trim()
def properties = new File(basedir, 'src/main/resources/application.properties').getText('UTF-8').trim()

assert !properties.contains(oldCiphertext)
assert properties.startsWith('app.rsa.secret=ENC(') && properties.endsWith(')')

def migrated = properties.substring('app.rsa.secret=ENC('.length(), properties.length() - 1)
def decoded = Base64.decoder.decode(migrated)
def expectedHeader = 'JASYPT-HYBRID-GCM2\0'.getBytes(StandardCharsets.UTF_8)
assert decoded.length > expectedHeader.length
for (int i = 0; i < expectedHeader.length; i++) {
    assert decoded[i] == expectedHeader[i]
}

assert log.contains('app.rsa.secret=DEC(it-rsa-secret)')
