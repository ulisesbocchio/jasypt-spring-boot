assert new File(basedir, 'src/main/resources/application.properties').text ==~ /app\.db\.username=demo\napp\.db\.password=ENC\([^)]+\)\n/
assert new File(basedir, 'target/used.txt').text == 'user=demo password=s3cret-db-pass'
assert !new File(basedir, 'build.log').text.contains('s3cret-db-pass')
