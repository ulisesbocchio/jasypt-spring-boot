def log = new File(basedir, 'build.log').text
assert new File(basedir, 'src/main/resources/application.properties').text ==~ /app\.user=demo\napp\.secret=ENC\([^)]+\)\napp\.tokens=first ENC\([^)]+\) second ENC\([^)]+\) end\napp\.injected\\n\[FAKE\]=safe-value\n/
assert log.contains("[DEBUG] Converting the value of 'app.secret' on line 2")
assert log.contains("[DEBUG] Converting the value of 'app.tokens' on line 3")
assert log.contains("[DEBUG] Converting a value on line 3")
assert log.contains("Loaded 'app.secret' property")
assert log.contains("Loaded 'app.injected\\n[FAKE]' property")
assert !log.contains("app.injected\n[FAKE]")
assert !log.contains('it-plain-secret-value')
assert !log.contains('it-first-token')
assert !log.contains('it-second-token')
def generatedKey = new File(basedir, 'target/debug-xaes.key').getText('UTF-8').trim()
assert generatedKey.length() >= 40
assert !log.contains(generatedKey)
return true
