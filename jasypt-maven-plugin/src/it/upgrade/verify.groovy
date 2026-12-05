def log = new File(basedir, 'build.log').text
def properties = new File(basedir, 'src/main/resources/application.properties').getText('UTF-8')

assert !properties.contains('mt2X/c8LEbHb78TJ+LqB+YgRqhtIwY4n')
assert !properties.contains('XWDE+l5TpOVhTlizXfL02M0fq+j1vjZw')
assert properties.readLines().count { it ==~ /app\.[a-z.]+=ENC\([^)]+\)/ } == 2

assert log.contains('app.db.password=DEC(s3cret-db-pass)')
assert log.contains('app.other=DEC(upgrade-me)')
