assert !new File(basedir, 'pom.xml').exists()
assert new File(basedir, 'build.log').readLines().any { it ==~ /ENC\([A-Za-z0-9+\/=]+\)/ }
