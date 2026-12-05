def log = new File(basedir, 'build.log').text
def properties = new File(basedir, 'src/main/resources/application.properties').getText('UTF-8')

assert !properties.contains('O+qTPJHP0SNlRT3bhgFn+iShHIM02HvS')
assert !properties.contains('vZeOPBGJOvefH0g5lMBeYw==')
assert !properties.contains('DEC(')
assert properties.readLines().count { it ==~ /app\.[a-z.]+=ENC\([^)]+\)/ } == 3

assert log.contains('app.db.username=demo')
assert log.contains('app.db.password=DEC(s3cret-db-pass)')
assert log.contains('app.suffix.in.value=DEC(aaa)bbb)')
assert log.contains('app.not.encrypted.yet=DEC(pending)')
