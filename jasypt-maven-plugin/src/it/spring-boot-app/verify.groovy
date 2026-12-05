def log = new File(basedir, 'build.log').text
def properties = new File(basedir, 'src/main/resources/application.properties').getText('UTF-8')

assert properties.readLines().size() == 6
assert properties.startsWith('# demo application\nspring.application.name=spring-boot-app\napp.db.username=demo\n')
assert !properties.contains('DEC(')
assert properties.readLines().count { it ==~ /app\.[a-z.]+=ENC\([^)]+\)/ } == 3

assert log.contains('Tests run: 2, Failures: 0, Errors: 0, Skipped: 0')

assert log.contains('app.db.password=DEC(s3cret-db-pass)')
assert log.contains('app.api.key=DEC(key with spaces & symbols $1 = : #!)')
assert log.contains('app.suffix.in.value=DEC(aaa)bbb)')

assert log.contains('not changed')
assert !log.contains('NoClassDefFoundError')
assert !log.contains('Exception in thread')
