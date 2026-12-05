def log = new File(basedir, 'build.log').text
def properties = new File(basedir, 'src/main/resources/application.properties').getText('UTF-8')

assert !properties.contains('V26nDXH0fKdc5JSeQB1PTEHjiwrwFZZwFr')
assert properties.contains('app.db.user=demo')
// "SlNCA" is the base64 of the header that values written since 5.0 start with
assert properties.readLines().count { it ==~ /app\.db\.password=ENC\(SlNCA[^)]+\)/ } == 1

// the second goal reads the new value without the legacy decryption setting
assert log.contains('app.db.password=DEC(legacy secret value)')
