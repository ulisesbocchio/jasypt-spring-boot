def properties = new File(basedir, 'src/main/resources/application.properties').getText('ISO-8859-1')

// read and written as ISO-8859-1, the project.build.sourceEncoding of the project
assert properties ==~ /# contraseña\napp\.greeting=ENC\([^)]+\)\n/
// with the wrong encoding the goal stops instead of garbling the file
def log = new File(basedir, 'build.log').text
assert log.contains('as UTF-8')
assert log.contains('jasypt.plugin.encoding')
