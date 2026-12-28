assert new File(basedir, 'src/main/resources/application.properties').text ==~ /a\.secret=CIPHER\{[^}]+\}\nb\.other=DEC\(untouched\)\n/
assert new File(basedir, 'build.log').text.contains('a.secret=PLAIN[top secret]')
assert new File(basedir, 'target/loaded.txt').text == 'top secret'
