def log = new File(basedir, 'build.log').text
def properties = new File(basedir, 'src/main/resources/application.properties').getText('UTF-8')

assert properties.contains('app.db.password=ENC(')
assert log.contains('app.db.password=DEC(s3cret-db-pass)')

assert !log.contains('NoClassDefFoundError')
assert !log.contains('Exception in thread')
assert !new File(basedir, 'project.log').exists()
