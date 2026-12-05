def log = new File(basedir, 'build.log').text
def yaml = new File(basedir, 'src/main/resources/application.yml').getText('UTF-8')
def lines = yaml.readLines()

// each placeholder was replaced as a whole; quotes and comments are where they were
assert lines.size() == 11
assert lines[5] == '  user: demo'
assert lines[6] ==~ /  quoted: "ENC\([^)]+\)"   # the secret is aaa\)bbb in both files/
assert lines[7] ==~ /  single: 'ENC\([^)]+\)' # single quotes \(too\)/
assert lines[8] ==~ /  bare: ENC\([^)]+\) # rotate \(monthly\)/
assert lines[9] ==~ /  plain: ENC\([^)]+\)/
assert lines[10] ==~ /  list: \["ENC\([^)]+\)", "ENC\([^)]+\)"\]/

assert log.contains('Tests run: 2, Failures: 0, Errors: 0, Skipped: 0')

// printed by decrypt, with the first password and again after reencrypt with the new one
def expected = [
        '  quoted: "DEC(aaa)bbb)"   # the secret is aaa)bbb in both files',
        "  single: 'DEC(ccc)ddd)' # single quotes (too)",
        '  bare: DEC(eee)fff) # rotate (monthly)',
        '  plain: DEC(ggg)hhh)',
        '  list: ["DEC(i)j)", "DEC(k)l)"]']
for (line in expected) {
    assert log.count(line + System.lineSeparator()) == 2 || log.count(line + '\n') == 2
}

// the unclear line stopped the goal and the file is as it was
assert log.contains("Error Encrypting: cannot tell where the value of 'app.password' on line 2 ends")
assert !log.contains('mmm)nnn')
assert new File(basedir, 'config/unclear.properties').getText('UTF-8') == 'app.user=demo\napp.password=DEC(mmm)nnn) and more\n'

return true
