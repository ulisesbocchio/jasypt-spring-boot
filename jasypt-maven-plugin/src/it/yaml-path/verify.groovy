def log = new File(basedir, 'build.log').text
def yaml = new File(basedir, 'config/secrets.yml').getText('UTF-8')

assert !yaml.contains('DEC(')
assert yaml.startsWith('# selected with jasypt.plugin.path\nmail:\n  host: smtp.example.org\n  username: ENC(')
assert yaml ==~ /(?s).*\n  password: "ENC\([^)]+\)"\ntokens: \[ENC\([^)]+\), ENC\([^)]+\)\]\n/

assert log.contains('  username: DEC(name@example.org)')
assert log.contains('  password: "DEC(my-pass)word)"')
assert log.contains('tokens: [DEC(alpha), DEC(beta)]')
