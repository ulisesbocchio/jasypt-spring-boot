def log = new File(basedir, 'build.log').text
def properties = new File(basedir, 'src/main/resources/application.properties').getText('UTF-8')

assert !properties.contains('C6tC9vpXqcuvX04bGNTE1qQK2FjAyCmFqPabbd1ZIAROoRDTR36MO0D')
assert properties.contains('app.db.user=demo')
assert properties.readLines().count { it ==~ /app\.db\.password=ENC\([^)]+\)/ } == 1

// the second goal reads the new value with the current defaults
assert log.contains('app.db.password=DEC(legacy secret value)')
