def lines = new File(basedir, 'build.log').readLines()

assert lines.any { it ==~ /ENC\([A-Za-z0-9+\/=]+\)/ }
assert lines.contains('pinned settings (value)')

def encrypted = lines.findAll { it ==~ /ENC\([A-Za-z0-9+\/=]+\)/ }
assert encrypted.size() == 2
def bytes = Base64.decoder.decode(encrypted.last().substring(4, encrypted.last().length() - 1))
def key = javax.crypto.SecretKeyFactory.getInstance('PBEWITHHMACSHA512ANDAES_256')
        .generateSecret(new javax.crypto.spec.PBEKeySpec('it-password'.toCharArray()))
def cipher = javax.crypto.Cipher.getInstance('PBEWITHHMACSHA512ANDAES_256')
cipher.init(javax.crypto.Cipher.DECRYPT_MODE, key,
        new javax.crypto.spec.PBEParameterSpec(Arrays.copyOfRange(bytes, 0, 16), 210000,
                new javax.crypto.spec.IvParameterSpec(Arrays.copyOfRange(bytes, 16, 32))))
assert new String(cipher.doFinal(Arrays.copyOfRange(bytes, 32, bytes.length)), 'UTF-8') == 'aaa)bbb'
