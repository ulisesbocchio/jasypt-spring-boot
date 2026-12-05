assert !new File(basedir, 'src').exists()
assert new File(basedir, 'etc/secrets.properties').text ==~ /app\.db\.password=ENC\([^)]+\)\n/
assert new File(basedir, 'build.log').text.contains('app.db.password=DEC(s3cret-db-pass)')
