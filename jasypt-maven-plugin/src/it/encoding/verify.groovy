def properties = new File(basedir, 'src/main/resources/application.properties').getText('UTF-8')

// the file is still UTF-8 and the text around the placeholder is untouched
assert properties ==~ /# contraseña de la aplicación — 密码\napp\.greeting=ENC\([^)]+\)\n/
// the value was read as UTF-8 before it was encrypted
assert new File(basedir, 'target/greeting.txt').getText('UTF-8') == 'grüß dich'
