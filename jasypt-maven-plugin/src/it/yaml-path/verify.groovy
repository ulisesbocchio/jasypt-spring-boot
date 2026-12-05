def log = new File(basedir, 'build.log').text
def yaml = new File(basedir, 'config/secrets.yml').getText('UTF-8')
def lines = yaml.readLines()

assert !yaml.contains('DEC(')
assert yaml.startsWith('# selected with jasypt.plugin.path\nmail:\n  host: smtp.example.org\n  username: ENC(')
assert lines.size() == 11
assert lines[4] ==~ /  password: "ENC\([^)]+\)"/
assert lines[5] ==~ /tokens: \[ENC\([^)]+\), ENC\([^)]+\)\]/
assert lines[6] == "# a value ends at the first ')': what follows a placeholder is kept as it is"
assert lines[7] ==~ /i: "ENC\([^)]+\)" # note \(x\)/
assert lines[8] ==~ /j: ENC\([^)]+\) \(see docs\)/
assert lines[9] ==~ /k: "ENC\([^)]+\)"/
assert lines[10] ==~ /l: "ENC\([^)]+\)" # note/

assert log.contains('  username: DEC(name@example.org)')
assert log.contains('  password: "DEC(my-password)"')
assert log.contains('tokens: [DEC(alpha), DEC(beta)]')
assert log.contains('i: "DEC(aaa)" # note (x)')
assert log.contains('j: DEC(aaa) (see docs)')
assert log.contains('k: "DEC(aaa)"')
assert log.contains('l: "DEC(aaa)" # note')

return true
