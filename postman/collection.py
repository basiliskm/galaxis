import datetime, io, json, pathlib, re, sys, time, uuid
import urllib.error, urllib.request

REPO = pathlib.Path(__file__).resolve().parent.parent
MODE = sys.argv[1] if len(sys.argv) > 1 else 'write'
OUT = REPO / 'postman'
FILES = {'cv', 'file'}
CONTENT_TYPES = {'.pdf': 'application/pdf', '.png': 'image/png'}
NUMERIC = {'companyId', 'categoryId', 'employmentStatusId', 'signupCityId', 'sizeId', 'sectorId', 'officeCityId',
           'candidateCityId', 'technologyId', 'otherTechnologyId'}

CANDIDATE, RECRUITER, ADMIN, EMPLOYER = 'candidateToken', 'recruiterToken', 'adminToken', 'employerToken'

def step(name, method, path, *, auth=None, body=None, form=None, expect=200, save=None, check=None,
         code=None, pre=None, description=None, binary=False, base='baseUrl', mail_code=None):
    return dict(name=name, method=method, path=path, auth=auth, body=body, form=form, expect=expect,
                save=save or {}, check=check or {}, code=code, pre=pre, description=description, binary=binary,
                base=base, mail_code=mail_code)

WAIT_FOR_MAIL = "// The email leaves after the commit, a moment later.\nsetTimeout(() => {}, 1500);"

def read_code(email, var, subject=None):

    query = 'to:' + email + ('%20subject:' + subject if subject else '')
    return step('Read the code from the email (Mailpit)', 'GET', '/api/v1/search?query=' + query + '&limit=1',
                base='mailpitUrl', pre=WAIT_FOR_MAIL, mail_code=var,
                description='Mailpit (docker compose) catches every email of the backend; its API gives the newest one '
                            'for the address, and the test keeps the 5-digit code. With a real mail server, read the '
                            'code in the inbox and set {{' + var + '}} by hand.')

SIGNUP = {'username': 'maria_{{run}}', 'email': 'maria.{{run}}@example.com', 'firstname': 'Maria',
          'lastname': 'Candidate', 'employmentStatusId': '{{employmentStatusId}}', 'jobCategoryIds': ['{{categoryId}}'],
          'birthDate': '1990-05-01', 'cityId': '{{candidateCityId}}',
          'technologies': [{'technologyId': '{{technologyId}}', 'level': 6}]}
PASSWORDS = {'password': '{{password}}', 'confirmPassword': '{{password}}'}

# Ένα έγκυρο ΑΦΜ ανά εκτέλεση: 8 τυχαία ψηφία και το ψηφίο ελέγχου.
NEW_VAT = ("const digits = Array.from({ length: 8 }, () => Math.floor(Math.random() * 10));\n"
           "const sum = digits.reduce((total, d, i) => total + d * 2 ** (8 - i), 0);\n"
           "pm.collectionVariables.set('vatNumber', digits.join('') + (sum % 11) % 10);")

EMPLOYER_SIGNUP = {'username': 'eleni_{{run}}', 'email': 'eleni.{{run}}@example.com', 'firstname': 'Eleni', 'lastname': 'Employer',
            'companyName': 'Orbit {{run}}', 'vatNumber': '{{vatNumber}}', 'cityId': '{{signupCityId}}',
            'website': 'https://orbit.example'}

INTERVIEW_AT = "pm.collectionVariables.set('interviewAt', new Date(Date.now() + 7 * 86400000).toISOString());"

FOLDERS = [
    ('1. Setup (admin)', 'The administrator creates a company and a recruiter for it. The environment already holds the standing '
                         'admin (admin@galaxis.local, Admin12345!); with STANDING_USERS=false, use ADMIN_EMAIL and '
                         'ADMIN_PASSWORD of .env instead. The login accepts the username or the email.', [
        step('Log in as admin', 'POST', '/api/auth/login',
             body={'username': '{{adminEmail}}', 'password': '{{adminPassword}}'},
             save={ADMIN: 'token'}, check={'user.admin': True},
             pre="// A new suffix for every run, so that emails and names never collide.\n"
                 "pm.collectionVariables.set('run', Date.now().toString(36));",
             description='Every run of the collection starts here: it picks a new {{run}} suffix for emails and names.'),
        step('Categories (public)', 'GET', '/api/categories', save={'categoryId': '0.id'}),
        step('Create a company', 'POST', '/api/companies', auth=ADMIN, expect=201, pre=NEW_VAT,
             body={'name': 'Postman Co {{run}}', 'vatNumber': '{{vatNumber}}', 'website': 'https://postman.example',
                   'description': 'Created by the Postman collection'},
             save={'companyId': 'id'},
             description='Every new company needs a valid tax number (AFM); the pre-request script makes one.'),
        step('Create a recruiter for the company', 'POST', '/api/users/recruiters', auth=ADMIN, expect=201,
             body={'username': 'recruiter_{{run}}', 'email': 'recruiter.{{run}}@example.com', 'password': '{{password}}',
                   'firstname': 'Anna', 'lastname': 'Recruiter', 'companyId': '{{companyId}}'},
             check={'type': 'RECRUITER', 'admin': False, 'username': 'recruiter_{{run}}', 'active': True}),
        step('Recruiter accounts', 'GET', '/api/users?role=RECRUITER&page=0&size=20', auth=ADMIN),
    ]),
    ('2. Accounts', 'A candidate signs up in three calls: the details ask for a code by email, the code gives a '
                    'one-time token, and the token with the password creates the account. The code is read from '
                    'Mailpit (http://localhost:8025). The candidate logs in with the username, the recruiter with '
                    'the email. A wrong password and an unknown user get the same answer.', [
        step('Employment statuses (public)', 'GET', '/api/code-lists/EMPLOYMENT_STATUS',
             save={'employmentStatusId': '0.id'},
             description='The values of a code list, for the dropdowns of the sign-up form. The job categories are '
                         'the list JOB_CATEGORY (also served as /api/categories).'),
        step('Cities (public)', 'GET', '/api/code-lists/CITY', save={'candidateCityId': '0.id'}),
        step('Technologies (public)', 'GET', '/api/code-lists/TECHNOLOGY',
             save={'technologyId': '0.id', 'otherTechnologyId': '1.id'},
             description='Every technology has a group (groupId), a value of the list TECH_GROUP: languages, '
                         'frameworks, databases, tools. A level is a number from 1 to 10.'),
        step('Under 18: no code', 'POST', '/api/auth/register/code', expect=400, code='BirthDateInvalidArgument',
             body={**SIGNUP, 'birthDate': '2015-01-01', 'language': 'en'},
             description='A candidate gives a date of birth (18 to 100 years old), a city and 1 to 20 technologies, '
                         'each with a level from 1 to 10.'),
        step('A technology without a level', 'POST', '/api/auth/register/code', expect=400,
             code='SkillLevelInvalidArgument',
             body={**SIGNUP, 'technologies': [{'technologyId': '{{technologyId}}'}], 'language': 'en'}),
        step('Ask for a sign-up code', 'POST', '/api/auth/register/code', expect=202,
             body={**SIGNUP, 'language': 'en'}, save={'verificationId': 'verificationId'},
             check={'resendAfterSeconds': 60},
             description='Checks the details (free username and email, values of the code lists) and emails a '
                         '5-digit code, valid for 10 minutes. No account exists yet.'),
        read_code('maria.{{run}}@example.com', 'verificationCode'),
        step('A wrong code', 'POST', '/api/auth/verifications/{{verificationId}}', expect=400,
             code='VERIFICATION_CODE_INVALID', body={'code': '00000'},
             description='The codes are 10000-99999, so 00000 is always wrong. Five wrong codes block the code.'),
        step('Confirm the code', 'POST', '/api/auth/verifications/{{verificationId}}',
             body={'code': '{{verificationCode}}'}, save={'signupToken': 'verificationToken'},
             description='The right code gives a one-time token for the next call, valid for 15 minutes.'),
        step('Register as a candidate', 'POST', '/api/auth/register', expect=201,
             body={**SIGNUP, **PASSWORDS, 'verificationToken': '{{signupToken}}'},
             check={'type': 'CANDIDATE', 'admin': False, 'username': 'maria_{{run}}', 'birthDate': '1990-05-01',
                    'technologies.0.level': 6}),
        step('The same username again', 'POST', '/api/auth/register', expect=409, code='UsernameAlreadyExists',
             body={**SIGNUP, 'email': 'maria.other.{{run}}@example.com', 'lastname': 'Other', **PASSWORDS,
                   'verificationToken': '{{signupToken}}'}),
        step('A token works once', 'POST', '/api/auth/register', expect=400, code='VERIFICATION_TOKEN_INVALID',
             body={**SIGNUP, 'username': 'maria2_{{run}}', 'email': 'maria.other.{{run}}@example.com', **PASSWORDS,
                   'verificationToken': '{{signupToken}}'},
             description='The token was used by the sign-up above; it is also bound to the email it was sent to.'),
        step('Log in as the candidate (username)', 'POST', '/api/auth/login',
             body={'username': 'maria_{{run}}', 'password': '{{password}}'}, save={CANDIDATE: 'token'}),
        step('Log in as the recruiter (email)', 'POST', '/api/auth/login',
             body={'username': 'recruiter.{{run}}@example.com', 'password': '{{password}}'}, save={RECRUITER: 'token'}),
        step('Who am I', 'GET', '/api/auth/me', auth=CANDIDATE,
             check={'username': 'maria_{{run}}', 'email': 'maria.{{run}}@example.com'}),
        step('Keep a CV in the account', 'PUT', '/api/account/cv', auth=CANDIDATE, form={'file': 'sample-cv.pdf'},
             check={'cvFileName': 'sample-cv.pdf'},
             description='A candidate keeps one PDF (up to 5 MB) in the account; a new upload replaces it and '
                         'DELETE /api/account/cv removes it. The sign-up can carry it too: POST /api/auth/register '
                         'as multipart, with the same JSON in the part data and the PDF in the part cv.'),
        step('My CV', 'GET', '/api/account/cv', auth=CANDIDATE, binary=True),
        step('Wrong password', 'POST', '/api/auth/login', expect=401, code='INVALID_CREDENTIALS',
             body={'username': 'maria_{{run}}', 'password': 'Not-the-password1!'}),
        step('Unknown user: the same answer', 'POST', '/api/auth/login', expect=401, code='INVALID_CREDENTIALS',
             body={'username': 'nobody_{{run}}', 'password': 'Not-the-password1!'}),
    ]),
    ('3. Job postings', "The recruiter writes a draft and publishes it. A draft is visible only to the company's recruiters.", [
        step('Create a draft', 'POST', '/api/jobs', auth=RECRUITER, expect=201,
             body={'title': 'Java Developer {{run}}', 'description': 'Spring Boot, JPA, MySQL.',
                   'categoryId': '{{categoryId}}', 'cityId': '{{candidateCityId}}', 'workMode': 'HYBRID',
                   'employmentType': 'FULL_TIME', 'experienceLevel': 'MID', 'salaryMin': 30000, 'salaryMax': 42000, 'openings': 1,
                   'technologies': [{'technologyId': '{{technologyId}}', 'level': 6}]},
             save={'jobUuid': 'uuid'}, check={'status': 'DRAFT', 'managedByYou': True, 'technologies.0.level': 6},
             description='Up to 10 technologies; the level (1 to 10) is the lowest one the job accepts, or null for any level. '
                         'cityId is a value of the list CITY, required unless the job is REMOTE.'),
        step('A candidate cannot see the draft', 'GET', '/api/jobs/{{jobUuid}}', auth=CANDIDATE, expect=404),
        step('Publish', 'POST', '/api/jobs/{{jobUuid}}/publish', auth=RECRUITER, check={'status': 'OPEN'}),
        step('Search the catalogue', 'GET', '/api/jobs?q=Java&page=0&size=10', auth=CANDIDATE),
        step('Search by technology', 'GET', '/api/jobs?q={{run}}&technologyId={{otherTechnologyId}}&technologyId={{technologyId}}',
             auth=CANDIDATE, check={'totalElements': 1},
             description='Repeat technologyId for more: a job matches if it asks for any of them.'),
        step('A technology the job does not ask for', 'GET', '/api/jobs?q={{run}}&technologyId={{otherTechnologyId}}',
             auth=CANDIDATE, check={'totalElements': 0}),
        step('Filter by city, experience and salary', 'GET',
             '/api/jobs?q={{run}}&cityId={{candidateCityId}}&experienceLevel=MID&experienceLevel=SENIOR&withSalary=true'
             '&sort=salaryMax,desc', auth=CANDIDATE, check={'totalElements': 1},
             description='Repeat categoryId, technologyId, companyId, sectorId, workMode, employmentType or experienceLevel '
                         'for more: a job matches any of them. sort: createdAt, title, salaryMax or applicationDeadline.'),
        step('One job, as the candidate', 'GET', '/api/jobs/{{jobUuid}}', auth=CANDIDATE,
             check={'acceptingApplications': True, 'managedByYou': False}),
    ]),
    ('4. Hiring', 'From the application to the hire. The job has one opening, so accepting the offer fills it. '
                  'The CV is postman/sample-cv.pdf: if Postman cannot find it, pick it again in the Body tab.', [
        step('Apply with the CV of the account', 'POST', '/api/jobs/{{jobUuid}}/applications', auth=CANDIDATE, expect=201,
             form={'coverLetter': 'I would love to join your team.'},
             save={'applicationUuid': 'uuid'}, check={'status': 'SUBMITTED', 'cvFileName': 'sample-cv.pdf'},
             description='Without a cv part the application gets its own copy of the account CV: changing the account '
                         'CV later does not change it. A cv part sends another PDF for this application only.'),
        step('Apply twice', 'POST', '/api/jobs/{{jobUuid}}/applications', auth=CANDIDATE, expect=409,
             form={'cv': 'sample-cv.pdf'}, code='ApplicationAlreadyExists'),
        step('My applications', 'GET', '/api/applications/mine', auth=CANDIDATE),
        step('Applications of the job', 'GET', '/api/jobs/{{jobUuid}}/applications', auth=RECRUITER),
        step('Screen', 'POST', '/api/applications/{{applicationUuid}}/screen', auth=RECRUITER,
             body={'comment': 'Good CV'}, check={'status': 'SCREENING'}),
        step('Schedule an interview', 'POST', '/api/applications/{{applicationUuid}}/interviews', auth=RECRUITER,
             expect=201, pre=INTERVIEW_AT,
             body={'scheduledAt': '{{interviewAt}}', 'location': 'Athens office', 'notes': 'Bring your portfolio'},
             check={'status': 'INTERVIEW'}),
        step('Make an offer', 'POST', '/api/applications/{{applicationUuid}}/offer', auth=RECRUITER,
             body={'comment': 'Welcome aboard'}, check={'status': 'OFFERED'}),
        step('Statistics', 'GET', '/api/jobs/{{jobUuid}}/stats', auth=RECRUITER,
             check={'openOffers': 1, 'remainingOpenings': 0}),
        step('Accept the offer', 'POST', '/api/applications/{{applicationUuid}}/accept-offer', auth=CANDIDATE,
             body={'comment': 'Thank you!'}, check={'status': 'HIRED'}),
        step('The job is now filled', 'GET', '/api/jobs/{{jobUuid}}', auth=RECRUITER, check={'status': 'FILLED'}),
        step('The application with its history', 'GET', '/api/applications/{{applicationUuid}}', auth=CANDIDATE,
             check={'status': 'HIRED'}),
        step('Download the CV', 'GET', '/api/applications/{{applicationUuid}}/cv', auth=RECRUITER, binary=True),
    ]),
    ('5. Access rules', 'What each role may not do. Hidden things answer 404, forbidden actions 403, no token 401.', [
        step('No token', 'GET', '/api/jobs', expect=401),
        step('A candidate cannot create jobs', 'POST', '/api/jobs', auth=CANDIDATE, expect=403,
             body={'title': 'x', 'description': 'x', 'categoryId': '{{categoryId}}', 'workMode': 'REMOTE',
                   'employmentType': 'FULL_TIME', 'experienceLevel': 'MID', 'openings': 1}),
        step('Admins do not see applications', 'GET', '/api/applications/{{applicationUuid}}', auth=ADMIN, expect=403),
        step('Only admins list users', 'GET', '/api/users', auth=RECRUITER, expect=403),
    ]),
    ('6. Logout', 'The logout ends every token of the user that was issued before it; the user_log gets a LOGOUT line.', [
        step('Log out', 'POST', '/api/auth/logout', auth=CANDIDATE, expect=204),
        step('The old token no longer works', 'GET', '/api/auth/me', auth=CANDIDATE, expect=401, code='TOKEN_REVOKED'),
    ]),
    ('7. Forgotten password', 'The same three calls give a new password. Every email gets the same 202, so the answer '
                              'does not tell whether an account exists; only an active account gets the email. The new '
                              'password ends every older token of the user.', [
        step('Unknown email: the same answer', 'POST', '/api/auth/password-reset/code', expect=202,
             body={'email': 'nobody.{{run}}@example.com', 'language': 'en'}),
        step('Ask for a reset code', 'POST', '/api/auth/password-reset/code', expect=202,
             body={'email': 'maria.{{run}}@example.com', 'language': 'en'}, save={'verificationId': 'verificationId'}),
        read_code('maria.{{run}}@example.com', 'verificationCode', subject='reset'),
        step('Confirm the code', 'POST', '/api/auth/verifications/{{verificationId}}',
             body={'code': '{{verificationCode}}'}, save={'resetToken': 'verificationToken'}),
        step('Set the new password', 'POST', '/api/auth/password-reset', expect=204,
             body={'verificationToken': '{{resetToken}}', 'password': '{{newPassword}}',
                   'confirmPassword': '{{newPassword}}'}),
        step('The old password no longer works', 'POST', '/api/auth/login', expect=401, code='INVALID_CREDENTIALS',
             body={'username': 'maria_{{run}}', 'password': '{{password}}'}),
        step('Log in with the new password', 'POST', '/api/auth/login',
             body={'username': 'maria_{{run}}', 'password': '{{newPassword}}'},
             save={CANDIDATE: 'token'}, check={'user.username': 'maria_{{run}}'}),
    ]),
    ('8. Value lists (admin)', 'The admin edits the lists that have no enum in the code (JOB_CATEGORY, EMPLOYMENT_STATUS, '
                               'CITY): new values, changes (one name, the same in every language; a specialty also has an '
                               'icon, a city a Greek name and a place on the home map), order, deactivation. A value that some '
                               'record uses is only deactivated (the forms stop offering it); an unused value is '
                               'deleted. The other lists are shown but never change.', [
        step('Every list', 'GET', '/api/code-lists', auth=ADMIN,
             description='editable = false: the code depends on every value of the list (roles, stages, ...).'),
        step('Add a city', 'POST', '/api/code-lists/CITY/values', auth=ADMIN, expect=201,
             body={'description': 'Postman City {{run}}', 'descriptionEl': 'Πόλη Postman {{run}}', 'mapX': 180, 'mapY': 200},
             save={'cityId': 'id'}, check={'active': True, 'uses': 0, 'mapX': 180, 'mapY': 200},
             description='It goes to the end of the list; its code (CITY_...) is made from the name. descriptionEl is '
                         'shown when the screen is in Greek; mapX / mapY place it on the home map (400 x 340).'),
        step('The same name again', 'POST', '/api/code-lists/CITY/values', auth=ADMIN, expect=409,
             code='CodeListValueAlreadyExists', body={'description': 'postman city {{run}}'}),
        step('Rename the city', 'PUT', '/api/code-lists/CITY/values/{{cityId}}', auth=ADMIN,
             body={'description': 'Postman Town {{run}}', 'descriptionEl': 'Πόλη Postman {{run}}', 'mapX': 190, 'mapY': 210},
             check={'description': 'Postman Town {{run}}', 'mapX': 190},
             description='The code stays, so every record that uses the value keeps it.'),
        step('Deactivate the city', 'PUT', '/api/code-lists/CITY/values/{{cityId}}/deactivate', auth=ADMIN,
             check={'active': False}, description='No longer offered in the forms (GET /api/code-lists/CITY).'),
        step('Activate it again', 'PUT', '/api/code-lists/CITY/values/{{cityId}}/activate', auth=ADMIN,
             check={'active': True}),
        step('A used value cannot be deleted', 'DELETE', '/api/code-lists/EMPLOYMENT_STATUS/values/{{employmentStatusId}}',
             auth=ADMIN, expect=409, code='CodeListValueInvalidState',
             description='The candidate of folder 2 has this employment status: deactivate it instead.'),
        step('A list of the code does not change', 'POST', '/api/code-lists/APP_ROLES/values', auth=ADMIN,
             expect=409, code='CodeListInvalidState', body={'description': 'Auditor'}),
        step('A technology needs a group', 'POST', '/api/code-lists/TECHNOLOGY/values', auth=ADMIN, expect=400,
             code='GroupInvalidArgument', body={'description': 'Postman Tech {{run}}'},
             description='TECHNOLOGY is grouped by TECH_GROUP (groupList of GET /api/code-lists): a new value sends '
                         'groupId, an active value of that list.'),
        step('Only admins edit the lists', 'GET', '/api/code-lists', auth=RECRUITER, expect=403),
        step('Delete the unused city', 'DELETE', '/api/code-lists/CITY/values/{{cityId}}', auth=ADMIN, expect=204),
    ]),
    ('9. Employer sign-up', 'An employer signs up with the company: the same three calls as a candidate, with the company '
                            'name, the tax number (AFM, 9 digits with a check digit), the city and the website. The '
                            'company is active at once and its employer is its Head of HR. A company is registered once: '
                            'the same tax number again is refused, and the Head of HR creates the other recruiters.', [
        step('Cities (public)', 'GET', '/api/code-lists/CITY', save={'signupCityId': '0.id'}, pre=NEW_VAT),
        step('Ask for an employer sign-up code', 'POST', '/api/auth/register/employer/code', expect=202,
             body={**EMPLOYER_SIGNUP, 'language': 'en'}, save={'verificationId': 'verificationId'}),
        read_code('eleni.{{run}}@example.com', 'verificationCode'),
        step('Confirm the code', 'POST', '/api/auth/verifications/{{verificationId}}',
             body={'code': '{{verificationCode}}'}, save={'signupToken': 'verificationToken'}),
        step('Register as an employer', 'POST', '/api/auth/register/employer', expect=201,
             body={**EMPLOYER_SIGNUP, **PASSWORDS, 'verificationToken': '{{signupToken}}'},
             check={'type': 'RECRUITER', 'active': True, 'company.hr': True},
             save={'employerCompanyId': 'company.id', 'employerUuid': 'uuid'}),
        step('Log in as the employer', 'POST', '/api/auth/login',
             body={'username': 'eleni_{{run}}', 'password': '{{password}}'}, save={EMPLOYER: 'token'}),
        step('The employer publishes at once', 'POST', '/api/jobs', auth=EMPLOYER, expect=201,
             body={'title': 'Go Developer {{run}}', 'description': 'Go, gRPC.', 'categoryId': '{{categoryId}}',
                   'workMode': 'REMOTE', 'employmentType': 'FULL_TIME', 'experienceLevel': 'MID', 'openings': 1},
             check={'status': 'DRAFT'}),
        step('The same tax number is registered already', 'POST', '/api/auth/register/employer/code', expect=409,
             code='RegisteredCompanyAlreadyExists',
             body={**EMPLOYER_SIGNUP, 'username': 'joiner_{{run}}', 'email': 'joiner.{{run}}@example.com',
                   'language': 'en'},
             description='A second employer of the same company asks its Head of HR for an account.'),
        step('The Head of HR adds a recruiter', 'POST', '/api/companies/{{employerCompanyId}}/recruiters',
             auth=EMPLOYER, expect=201,
             body={'username': 'petros_{{run}}', 'email': 'petros.{{run}}@example.com', 'password': '{{password}}',
                   'firstname': 'Petros', 'lastname': 'Recruiter'},
             check={'hr': False, 'active': True}, save={'hrRecruiterUuid': 'uuid'},
             description='With an initial password; the account is active at once.'),
        step('The recruiters of the company', 'GET', '/api/companies/{{employerCompanyId}}/recruiters', auth=EMPLOYER,
             check={'0.hr': True, '1.firstname': 'Petros'},
             description='Name, email, registration date, Head of HR and active. Its recruiters and admins see it.'),
        step('Another company\'s recruiter does not see them', 'GET', '/api/companies/{{employerCompanyId}}/recruiters',
             auth=RECRUITER, expect=403, code='RecruitersNotAuthorized'),
        step('Make the new recruiter Head of HR', 'PUT',
             '/api/companies/{{employerCompanyId}}/recruiters/{{hrRecruiterUuid}}/hr', auth=EMPLOYER, check={'hr': True}),
        step('Take the right back', 'DELETE',
             '/api/companies/{{employerCompanyId}}/recruiters/{{hrRecruiterUuid}}/hr', auth=EMPLOYER, check={'hr': False}),
        step('The last Head of HR stays', 'DELETE',
             '/api/companies/{{employerCompanyId}}/recruiters/{{employerUuid}}/hr', auth=EMPLOYER, expect=400,
             code='HeadOfHrInvalidArgument'),
    ]),
    ('10. Company page', 'Every company has a public page: description, mission, size, sectors, head office '
                         'and other offices, contact details and its open jobs. Its recruiters and the admins '
                         'edit it; only an admin changes a tax number that exists. The home map finds a company in '
                         'its head office and in its offices (cityIds of GET /api/companies).', [
        step('Company sizes (public)', 'GET', '/api/code-lists/COMPANY_SIZE', save={'sizeId': '1.id'}),
        step('Sectors (public)', 'GET', '/api/code-lists/SECTOR', save={'sectorId': '0.id'}),
        step('Cities (public)', 'GET', '/api/code-lists/CITY', save={'officeCityId': '1.id'}),
        step('The page of the company (public)', 'GET', '/api/companies/{{employerCompanyId}}',
             check={'name': 'Orbit {{run}}', 'editable': False, 'manageRecruiters': False}),
        step('The employer edits it', 'PUT', '/api/companies/{{employerCompanyId}}', auth=EMPLOYER,
             body={'name': 'Orbit {{run}}', 'vatNumber': '{{vatNumber}}', 'description': 'Developer tools.',
                   'mission': 'Make developers happy.', 'website': 'https://orbit.example', 'email': 'hello@orbit.example',
                   'phone': '+30 210 0000000', 'address': 'Panepistimiou 1', 'cityId': '{{signupCityId}}',
                   'sizeId': '{{sizeId}}', 'sectorIds': ['{{sectorId}}'], 'officeCityIds': ['{{officeCityId}}'],
                   'technologyIds': ['{{technologyId}}', '{{otherTechnologyId}}']},
             check={'mission': 'Make developers happy.', 'editable': True},
             description='The technologies of the company (up to 30), without levels.'),
        step('An employer does not change the tax number', 'PUT', '/api/companies/{{employerCompanyId}}', auth=EMPLOYER,
             expect=400, code='VatNumberInvalidArgument', pre=NEW_VAT,
             body={'name': 'Orbit {{run}}', 'vatNumber': '{{vatNumber}}', 'sectorIds': [], 'officeCityIds': [],
                   'technologyIds': []}),
        step('The employer uploads a logo', 'PUT', '/api/companies/{{employerCompanyId}}/logo', auth=EMPLOYER,
             form={'file': 'sample-logo.png'}, save={'logo': 'logo'},
             description='PNG, JPEG or WebP up to 2 MB. The logo is postman/sample-logo.png: if Postman cannot find it, '
                         'pick it again in the Body tab. The answer gives the file name for GET /api/images/{name}.'),
        step('The logo (public)', 'GET', '/api/images/{{logo}}'),
        step('A PDF is not a logo', 'PUT', '/api/companies/{{employerCompanyId}}/logo', auth=EMPLOYER,
             form={'file': 'sample-cv.pdf'}, expect=400, code='LogoInvalidArgument'),
        step('The employer uploads a profile picture', 'PUT', '/api/account/avatar', auth=EMPLOYER,
             form={'file': 'sample-logo.png'}, save={'avatar': 'avatar'}),
        step('The employer removes it', 'DELETE', '/api/account/avatar', auth=EMPLOYER, check={'avatar': None}),
        step('Only a candidate keeps a CV', 'PUT', '/api/account/cv', auth=EMPLOYER, form={'file': 'sample-cv.pdf'},
             expect=403),
        step('A candidate uploads a profile picture too', 'PUT', '/api/account/avatar', auth=CANDIDATE,
             form={'file': 'sample-logo.png'},
             description='Every role has a photo. Without one, the screens show an astronaut of the account.'),
        step('The candidate removes it', 'DELETE', '/api/account/avatar', auth=CANDIDATE,
             check={'avatar': None}),
        step('Another company\'s employer cannot edit it', 'PUT', '/api/companies/{{employerCompanyId}}', auth=RECRUITER,
             expect=403, code='CompanyNotAuthorized',
             body={'name': 'Orbit {{run}}', 'sectorIds': [], 'officeCityIds': [], 'technologyIds': []}),
    ]),
    ('11. My account', 'Every user changes their own name (a candidate also an optional profile: employment '
                       'status, up to 3 specialties, birth date, city, technologies), the password with the '
                       'current one, and the email with a code sent to the NEW address. A new password logs out '
                       'every other session and answers with a new token.', [
        step('Change my name', 'PUT', '/api/account', auth=EMPLOYER,
             body={'firstname': 'Eleni', 'lastname': 'Astrou', 'employmentStatusId': None, 'jobCategoryIds': []},
             check={'lastname': 'Astrou'}),
        step('A candidate changes their technologies', 'PUT', '/api/account', auth=CANDIDATE,
             body={'firstname': 'Maria', 'lastname': 'Candidate', 'employmentStatusId': '{{employmentStatusId}}',
                   'jobCategoryIds': ['{{categoryId}}'], 'birthDate': '1990-05-01', 'cityId': '{{candidateCityId}}',
                   'technologies': [{'technologyId': '{{technologyId}}', 'level': 9},
                                    {'technologyId': '{{otherTechnologyId}}', 'level': 3}],
                   'githubUsername': 'maria-galaxis'},
             check={'technologies.0.level': 9, 'githubUsername': 'maria-galaxis'},
             description='A candidate sends the date of birth, the city and the technologies with every change. The '
                         'GitHub account is optional: only the username, and the company sees '
                         'https://github.com/<username> in every application. Empty removes it.'),
        step('A GitHub username, not a link', 'PUT', '/api/account', auth=CANDIDATE, expect=400,
             code='VALIDATION_ERROR',
             body={'firstname': 'Maria', 'lastname': 'Candidate', 'employmentStatusId': '{{employmentStatusId}}',
                   'jobCategoryIds': ['{{categoryId}}'], 'birthDate': '1990-05-01', 'cityId': '{{candidateCityId}}',
                   'technologies': [{'technologyId': '{{technologyId}}', 'level': 9}],
                   'githubUsername': 'https://github.com/maria-galaxis'},
             description='The screens turn a pasted link into the username before they send it.'),
        step('A wrong current password', 'PUT', '/api/account/password', auth=EMPLOYER, expect=400,
             code='CurrentPasswordInvalidArgument',
             body={'currentPassword': 'Wrong#123', 'password': '{{newPassword}}', 'confirmPassword': '{{newPassword}}'}),
        step('An email that belongs to another account', 'POST', '/api/account/email/code', auth=EMPLOYER, expect=409,
             code='EmailAlreadyExists', body={'email': '{{adminEmail}}', 'language': 'en'}),
        step('Ask for a code at the new email', 'POST', '/api/account/email/code', auth=EMPLOYER, expect=202,
             body={'email': 'eleni.new.{{run}}@example.com', 'language': 'en'},
             save={'verificationId': 'verificationId'}),
        read_code('eleni.new.{{run}}@example.com', 'verificationCode'),
        step('Confirm the code', 'POST', '/api/auth/verifications/{{verificationId}}',
             body={'code': '{{verificationCode}}'}, save={'emailToken': 'verificationToken'}),
        step('The new email takes effect', 'PUT', '/api/account/email', auth=EMPLOYER,
             body={'verificationToken': '{{emailToken}}'}, check={'email': 'eleni.new.{{run}}@example.com'}),
        step('Change my password', 'PUT', '/api/account/password', auth=EMPLOYER,
             body={'currentPassword': '{{password}}', 'password': '{{newPassword}}', 'confirmPassword': '{{newPassword}}'},
             save={EMPLOYER: 'token'}),
        step('The new token works', 'GET', '/api/auth/me', auth=EMPLOYER, check={'email': 'eleni.new.{{run}}@example.com'}),
    ]),
    ('12. Administration', 'The admin searches the accounts by name, username or email, and gives or takes back the '
                           'administrator right next to the user type. Nobody changes their own right. A deactivated '
                           'account can be deleted.', [
        step('Search the accounts', 'GET', '/api/users?q=eleni_{{run}}&page=0&size=20', auth=ADMIN,
             save={'employerUuid': 'content.0.uuid'}, check={'totalElements': 1, 'content.0.admin': False}),
        step('The employer cannot see the accounts', 'GET', '/api/users', auth=EMPLOYER, expect=403),
        step('Make the employer an administrator', 'PUT', '/api/users/{{employerUuid}}/admin', auth=ADMIN,
             check={'admin': True, 'type': 'RECRUITER'}),
        step('Now the employer sees the accounts', 'GET', '/api/users?role=ADMIN&page=0&size=20', auth=EMPLOYER),
        step('Nobody changes their own right', 'DELETE', '/api/users/{{employerUuid}}/admin', auth=EMPLOYER,
             expect=400, code='AdminInvalidArgument'),
        step('Take the right back', 'DELETE', '/api/users/{{employerUuid}}/admin', auth=ADMIN,
             check={'admin': False, 'type': 'RECRUITER'}),
        step('The employer is out again', 'GET', '/api/users', auth=EMPLOYER, expect=403),
        step('A recruiter to delete', 'POST', '/api/users/recruiters', auth=ADMIN, expect=201,
             body={'username': 'temp_{{run}}', 'email': 'temp.{{run}}@example.com', 'password': '{{password}}',
                   'firstname': 'Temp', 'lastname': 'Recruiter', 'companyId': '{{companyId}}'},
             save={'tempUuid': 'uuid'}),
        step('An active account is not deleted', 'DELETE', '/api/users/{{tempUuid}}', auth=ADMIN, expect=409,
             code='UserInvalidState', description='The admin deactivates it first.'),
        step('Deactivate it', 'PUT', '/api/users/{{tempUuid}}/deactivate', auth=ADMIN, check={'active': False}),
        step('Delete it', 'DELETE', '/api/users/{{tempUuid}}', auth=ADMIN, expect=204,
             description='Its personal data, logins and files are erased. Its applications stay with the companies, '
                         'closed and without name, email, message or CV; its job postings and actions stay with the '
                         'company, and the screens show "Deleted user". The email and the username are free again.'),
        step('It is gone from the accounts', 'GET', '/api/users?q=temp_{{run}}', auth=ADMIN,
             check={'totalElements': 0}),
        step('Deleted once', 'DELETE', '/api/users/{{tempUuid}}', auth=ADMIN, expect=404, code='UserNotFound'),
    ]),
    ('13. Salary calculator', 'Gross to net for everyone, without login, with the rates of the active tax year. The admin '
                              'keeps the rates of every year; a new year stays inactive until someone checks it and '
                              'activates it.', [
        step('Net estimate for two gross salaries (public)', 'GET', '/api/salary/net?gross=20000&gross=40000',
             description='The "≈ net per month" of the job postings: 14 salaries, no children. An empty list while no '
                         'year is active. GET /api/salary/calculate?amount=1500&basis=GROSS&period=MONTHLY&payments=14'
                         '&children=0&age=35 gives the whole breakdown, and GET /api/salary/rates the active rates.'),
        step('A year has 12 or 14 salaries', 'GET',
             '/api/salary/calculate?amount=1500&basis=GROSS&period=MONTHLY&payments=13&children=0&age=35',
             expect=400, code='SalaryInvalidArgument'),
        step('Without login, no rates administration', 'GET', '/api/salary/years', expect=401),
        step('A candidate cannot either', 'GET', '/api/salary/years', auth=CANDIDATE, expect=403),
        step('The admin lists the years', 'GET', '/api/salary/years', auth=ADMIN),
        step('The rates of 2026', 'GET', '/api/salary/years/2026', auth=ADMIN, check={'taxYear': 2026}),
        step('A year exists once', 'POST', '/api/salary/years', auth=ADMIN, expect=409, code='SalaryRatesAlreadyExists',
             body={'taxYear': 2026, 'employeePct': 13.37, 'employerPct': 21.79, 'contributionCeiling': 7761.94,
                   'brackets': [{'maxAge': None, 'children': 0, 'upTo': None, 'ratePct': 22}],
                   'reductions': [{'children': 0, 'amount': 777, 'phaseOutFrom': None, 'phaseOutPer1000': 0}]}),
        step('Every scale ends with a bracket without limit', 'POST', '/api/salary/years', auth=ADMIN, expect=400,
             code='SalaryRatesInvalidArgument',
             body={'taxYear': 2100, 'employeePct': 13.37, 'employerPct': 21.79, 'contributionCeiling': 7761.94,
                   'brackets': [{'maxAge': None, 'children': 0, 'upTo': 10000, 'ratePct': 9}],
                   'reductions': [{'children': 0, 'amount': 777, 'phaseOutFrom': None, 'phaseOutPer1000': 0}]},
             description='Nothing is saved: the year 2100 is only an example of a wrong scale.'),
    ]),
    ('14. Login with Google or GitHub', 'The round trip to Google or GitHub happens in the browser '
                                        '(GET /api/auth/oauth2/authorization/{provider}) and cannot run here. These '
                                        'requests check what the API does around it.', [
        step('Providers that are open (public)', 'GET', '/api/auth/providers',
             description='google and github, only those with a client id and secret in the .env of the server '
                         '(GOOGLE_*, GITHUB_*). Empty: the screens show no buttons.'),
        step('A ticket that is not valid', 'POST', '/api/auth/oauth/ticket', body={'ticket': 'no-such-ticket'},
             expect=400, code='OAUTH_TICKET_INVALID',
             description='After Google or GitHub the browser lands on /oauth#ticket=..., and the screen trades the '
                         'ticket here once, within 2 minutes: a known user gets the JWT, and so does a new email, '
                         'which becomes a candidate with the email as username. With employer=true, or without a '
                         'first and last name from the provider, it gets the sign-up details and an identityToken.'),
        step('A sign-up needs the email code or Google / GitHub', 'POST', '/api/auth/register', expect=400,
             code='VALIDATION_ERROR',
             body={'username': 'nobody_oauth', 'email': 'nobody_oauth@example.com', 'password': '{{password}}',
                   'confirmPassword': '{{password}}', 'firstname': 'No', 'lastname': 'Proof',
                   'employmentStatusId': 1, 'jobCategoryIds': [1], 'birthDate': '1990-05-01', 'cityId': 1,
                   'technologies': [{'technologyId': 1, 'level': 5}], 'language': 'en'},
             check={'errors.emailProven': 'give either the verification token of the email or the identity token, '
                                          'not both'},
             description='The email is proven by verificationToken (the code of the email) or identityToken '
                         '(Google / GitHub), never both. Only with identityToken may the password be left out.'),
    ]),
    ('15. Messages', 'A recruiter of the company writes to a candidate who applied there; the candidate answers but '
                     'cannot start. Text and files (PDF, PNG, JPEG, WebP, Word, Excel, up to 5 MB). The live '
                     'notifications come from GET /api/events (text/event-stream) and are not part of this collection.', [
        step('A candidate cannot start a conversation', 'POST', '/api/conversations', auth=CANDIDATE, expect=403,
             body={'applicationUuid': '{{applicationUuid}}'}),
        step('The recruiter starts one from the application', 'POST', '/api/conversations', auth=RECRUITER,
             body={'applicationUuid': '{{applicationUuid}}'}, save={'conversationUuid': 'uuid'},
             check={'recruiter': True, 'company.name': 'Postman Co {{run}}', 'other.fullName': 'Maria Candidate'},
             description='The application must be one of the company of the recruiter. Until the first message, '
                         'nobody sees the conversation in the list.'),
        step('The same pair, the same conversation', 'POST', '/api/conversations', auth=RECRUITER,
             body={'applicationUuid': '{{applicationUuid}}'}, check={'uuid': '{{conversationUuid}}'}),
        step('The recruiter writes', 'POST', '/api/conversations/{{conversationUuid}}/messages', auth=RECRUITER,
             expect=201, form={'body': 'Hello Maria! When are you free for a call?'}, check={'mine': True},
             description='multipart/form-data: the text in the body part, a file in the file part, or both.'),
        step('And sends a PDF', 'POST', '/api/conversations/{{conversationUuid}}/messages', auth=RECRUITER,
             expect=201, form={'file': 'sample-cv.pdf'}, save={'messageId': 'id'},
             check={'file.contentType': 'application/pdf', 'file.name': 'sample-cv.pdf'},
             description='The type comes from the first bytes of the file, not from its name.'),
        step('A message needs text or a file', 'POST', '/api/conversations/{{conversationUuid}}/messages',
             auth=RECRUITER, expect=400, code='MessageInvalidArgument', form={'body': '   '}),
        step('The candidate has one conversation with unread messages', 'GET', '/api/conversations/unread',
             auth=CANDIDATE, check={'count': 1}, description='The number on the messages icon of the navbar.'),
        step('The candidate reads the messages', 'GET', '/api/conversations/{{conversationUuid}}/messages',
             auth=CANDIDATE, check={'0.body': 'Hello Maria! When are you free for a call?', '0.mine': False},
             description='The newest 30, oldest first; ?before={id} gives the ones before.'),
        step('The candidate opens the PDF', 'GET', '/api/conversations/{{conversationUuid}}/messages/{{messageId}}/file',
             auth=CANDIDATE, binary='inline',
             description='PDF and images open in the browser (inline); Word and Excel download (attachment).'),
        step('Read', 'POST', '/api/conversations/{{conversationUuid}}/read', auth=CANDIDATE, expect=204),
        step('Nothing unread any more', 'GET', '/api/conversations/{{conversationUuid}}', auth=CANDIDATE,
             check={'unread': 0}),
        step('The candidate answers', 'POST', '/api/conversations/{{conversationUuid}}/messages', auth=CANDIDATE,
             expect=201, form={'body': 'Thank you! Tomorrow at 10:00 works for me.'}),
        step('The recruiter has the answer unread', 'GET', '/api/conversations/{{conversationUuid}}', auth=RECRUITER,
             check={'unread': 1, 'lastMessage.body': 'Thank you! Tomorrow at 10:00 works for me.'},
             description='otherReadAt says until when the candidate read: the "Seen" of the screen.'),
        step('The candidate mutes it', 'PUT', '/api/conversations/{{conversationUuid}}/mute', auth=CANDIDATE,
             body={'muted': True}, check={'muted': True}),
        step('A new message while muted', 'POST', '/api/conversations/{{conversationUuid}}/messages', auth=RECRUITER,
             expect=201, form={'body': 'Great, talk to you tomorrow.'}),
        step('A muted conversation does not count', 'GET', '/api/conversations/unread', auth=CANDIDATE,
             check={'count': 0}, description='It still shows in the list, in bold, with its unread messages.'),
        step('Administrators have no conversations', 'GET', '/api/conversations', auth=ADMIN, expect=403),
        step('Another company does not see it', 'GET', '/api/conversations/{{conversationUuid}}', auth=EMPLOYER,
             expect=404, code='ConversationNotFound'),
        step('The candidate deletes it, for herself', 'DELETE', '/api/conversations/{{conversationUuid}}',
             auth=CANDIDATE, expect=204),
        step('The recruiter still has it', 'GET', '/api/conversations/{{conversationUuid}}', auth=RECRUITER,
             check={'uuid': '{{conversationUuid}}'}),
        step('The recruiter deletes it too', 'DELETE', '/api/conversations/{{conversationUuid}}', auth=RECRUITER,
             expect=204, description='Deleted by both: the messages and their files are gone for good.'),
        step('It is gone', 'GET', '/api/conversations/{{conversationUuid}}', auth=RECRUITER, expect=404,
             code='ConversationNotFound'),
    ]),
    ('16. Notification centre', 'The bell of the navbar and the panel at the top of the home page. The company hears of '
                                'new applications and of the answers of the candidate; the candidate of every step '
                                'of the company. New ones also arrive live as the event notification of GET '
                                '/api/events, which is not part of this collection.', [
        step('The recruiter has three unread', 'GET', '/api/notifications/unread', auth=RECRUITER,
             check={'count': 3}, description='The number on the bell: the application, the accepted offer and the '
                                             'filled job of folder 4.'),
        step('Newest first', 'GET', '/api/notifications?page=0&size=10', auth=RECRUITER,
             save={'notificationUuid': 'content.2.uuid'},
             check={'content.0.type': 'POSTING_FILLED', 'content.1.status': 'HIRED',
                    'content.1.candidate.fullName': 'Maria Candidate', 'content.2.type': 'NEW_APPLICATION'},
             description='No text is stored: the screen writes it from type and status, in the language of the user.'),
        step('The candidate heard of every step', 'GET', '/api/notifications', auth=CANDIDATE,
             check={'totalElements': 3, 'content.0.status': 'OFFERED', 'content.1.status': 'INTERVIEW',
                    'content.2.status': 'SCREENING'}),
        step('Only your own', 'POST', '/api/notifications/{{notificationUuid}}/read', auth=CANDIDATE, expect=404,
             code='NotificationNotFound'),
        step('Read one', 'POST', '/api/notifications/{{notificationUuid}}/read', auth=RECRUITER,
             check={'uuid': '{{notificationUuid}}', 'read': True},
             description='The screen does this when the user opens the notification.'),
        step('Unread only', 'GET', '/api/notifications?unread=true', auth=RECRUITER, check={'totalElements': 2}),
        step('Read all', 'POST', '/api/notifications/read', auth=RECRUITER, expect=204),
        step('Nothing unread any more', 'GET', '/api/notifications/unread', auth=RECRUITER, check={'count': 0}),
        step('Administrators have no notifications', 'GET', '/api/notifications', auth=ADMIN, expect=403),
    ]),
    ('17. Email notifications', 'What is still unread 5 minutes later, while the user is not in the app, also '
                                'arrives by email, in the language of the user: the notifications that came together '
                                'in one email, one per conversation until it is read. The emails leave from a job '
                                'that runs every minute and are not part of this collection.', [
        step('The language of the emails', 'PUT', '/api/account/preferences', auth=CANDIDATE,
             body={'language': 'el'}, check={'emailNotifications': True},
             description='The app sends it by itself when the user logs in or changes the language.'),
        step('Turn the emails off', 'PUT', '/api/account/preferences', auth=CANDIDATE,
             body={'emailNotifications': False}, check={'emailNotifications': False}),
        step('And on again', 'PUT', '/api/account/preferences', auth=CANDIDATE,
             body={'emailNotifications': True}, check={'emailNotifications': True}),
        step('Only el or en', 'PUT', '/api/account/preferences', auth=CANDIDATE, expect=400, body={'language': 'fr'}),
    ]),
]

# Postman

def raw_body(body):
    text = json.dumps(body, indent=2, ensure_ascii=False)
    for name in NUMERIC:
        text = text.replace(f'"{{{{{name}}}}}"', f'{{{{{name}}}}}')
    return text

def js_path(path):
    out = 'body'
    for part in path.split('.'):
        out += f'[{part}]' if part.isdigit() else f'.{part}'
    return out

def tests(s):
    lines = [f'pm.test("Status {s["expect"]}", () => pm.response.to.have.status({s["expect"]}));']
    if s['binary']:
        disposition = 'inline' if s['binary'] == 'inline' else 'attachment'
        lines.append(f'pm.test("A file ({disposition})", () => pm.expect(pm.response.headers.get("Content-Disposition")).to.include("{disposition}"));')
        return lines
    if s['save'] or s['check'] or s['code'] or s['mail_code']:
        lines.append('const body = pm.response.json();')
    if s['mail_code']:
        lines.append("const code = ((body.messages[0] || {}).Snippet || '').match(/\\b[0-9]{5}\\b/);")
        lines.append('pm.test("A 5-digit code in the email", () => pm.expect(code).to.not.be.null);')
        lines.append(f'if (code) pm.collectionVariables.set("{s["mail_code"]}", code[0]);')
    for var, path in s['save'].items():
        lines.append(f'pm.collectionVariables.set("{var}", {js_path(path)});')
    for path, value in s['check'].items():
        if isinstance(value, str) and '{{' in value:
            expected = 'pm.variables.replaceIn(' + json.dumps(value) + ')'
        else:
            expected = json.dumps(value)
        lines.append(f'pm.test("{path} is {value if isinstance(value, str) else json.dumps(value)}", () => pm.expect({js_path(path)}).to.eql({expected}));')
    if s['code']:
        lines.append(f'pm.test("Error code {s["code"]}", () => pm.expect(body.code).to.eql("{s["code"]}"));')
    return lines

def postman_item(s):
    path, _, query = s['path'].partition('?')
    base = '{{' + s['base'] + '}}'
    url = {'raw': base + s['path'], 'host': [base], 'path': [p for p in path.split('/') if p]}
    if query:
        url['query'] = [dict(zip(('key', 'value'), q.split('=', 1))) for q in query.split('&')]
    request = {'method': s['method'], 'url': url, 'header': []}
    if s['auth']:
        request['auth'] = {'type': 'bearer', 'bearer': [{'key': 'token', 'value': '{{' + s['auth'] + '}}', 'type': 'string'}]}
    else:
        request['auth'] = {'type': 'noauth'}
    if s['body'] is not None:
        request['header'].append({'key': 'Content-Type', 'value': 'application/json'})
        request['body'] = {'mode': 'raw', 'raw': raw_body(s['body']), 'options': {'raw': {'language': 'json'}}}
    if s['form'] is not None:
        fields = []
        for key, value in s['form'].items():
            if key in FILES:
                fields.append({'key': key, 'type': 'file', 'src': value})
            else:
                fields.append({'key': key, 'value': value, 'type': 'text'})
        request['body'] = {'mode': 'formdata', 'formdata': fields}
    if s['description']:
        request['description'] = s['description']
    events = [{'listen': 'test', 'script': {'type': 'text/javascript', 'exec': tests(s)}}]
    if s['pre']:
        events.insert(0, {'listen': 'prerequest', 'script': {'type': 'text/javascript', 'exec': s['pre'].split('\n')}})
    return {'name': s['name'], 'event': events, 'request': request}

def write():
    OUT.mkdir(exist_ok=True)
    collection = {
        'info': {
            '_postman_id': str(uuid.uuid5(uuid.NAMESPACE_URL, 'galaxis-postman')),
            'name': 'GalAxis',
            'description': 'The GalAxis API from start to finish: setup, accounts, job postings, the hiring '
                           'pipeline, the access rules, the logout and the forgotten password. Run the folders in '
                           'order (Run collection). Choose the "GalAxis local" environment and fill in adminEmail '
                           'and adminPassword. The email codes are read from Mailpit: start it with docker compose.',
            'schema': 'https://schema.getpostman.com/json/collection/v2.1.0/collection.json',
        },
        'item': [{'name': name, 'description': description, 'item': [postman_item(s) for s in steps]}
                 for name, description, steps in FOLDERS],
        'variable': [{'key': key, 'value': ''} for key in
                     ('run', ADMIN, RECRUITER, CANDIDATE, 'categoryId', 'employmentStatusId', 'companyId', 'jobUuid',
                      'applicationUuid', 'interviewAt', 'verificationId', 'verificationCode', 'signupToken',
                      'resetToken', 'cityId')],
    }
    environment = {
        'id': str(uuid.uuid5(uuid.NAMESPACE_URL, 'galaxis-postman-local')),
        'name': 'GalAxis local',
        'values': [
            {'key': 'baseUrl', 'value': 'http://localhost:8080', 'type': 'default', 'enabled': True},
            {'key': 'mailpitUrl', 'value': 'http://localhost:8025', 'type': 'default', 'enabled': True},
            {'key': 'adminEmail', 'value': 'admin@galaxis.local', 'type': 'default', 'enabled': True},
            {'key': 'adminPassword', 'value': 'Admin12345!', 'type': 'secret', 'enabled': True},
            {'key': 'password', 'value': 'Postman#2027', 'type': 'default', 'enabled': True},
            {'key': 'newPassword', 'value': 'Postman#2028', 'type': 'default', 'enabled': True},
        ],
    }
    (OUT / 'GalAxis.postman_collection.json').write_text(json.dumps(collection, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    (OUT / 'GalAxis.local.postman_environment.json').write_text(json.dumps(environment, indent=2) + '\n', encoding='utf-8')
    (OUT / 'sample-cv.pdf').write_bytes(sample_pdf())
    (OUT / 'sample-logo.png').write_bytes(sample_png())
    print('written', sum(len(s) for _, _, s in FOLDERS), 'requests')

def sample_png():
    """Ένα μικρό έγκυρο PNG 64x64: μπλε κύκλος σε διάφανο φόντο."""
    import struct, zlib
    size = 64
    rows = b''
    for y in range(size):
        rows += b'\x00'
        for x in range(size):
            inside = (x - 31.5) ** 2 + (y - 31.5) ** 2 <= 28 ** 2
            rows += bytes((44, 60, 180, 255) if inside else (0, 0, 0, 0))
    def chunk(kind, data):
        return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data))
    return (b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', size, size, 8, 6, 0, 0, 0))
            + chunk(b'IDAT', zlib.compress(rows)) + chunk(b'IEND', b''))

def sample_pdf():
    """Ένα μικρό αλλά έγκυρο PDF μίας σελίδας («Sample CV»)."""
    stream = b'BT /F1 24 Tf 72 720 Td (Sample CV - GalAxis) Tj ET'
    objects = [
        b'<< /Type /Catalog /Pages 2 0 R >>',
        b'<< /Type /Pages /Kids [3 0 R] /Count 1 >>',
        b'<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>',
        b'<< /Length %d >>\nstream\n' % len(stream) + stream + b'\nendstream',
        b'<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>',
    ]
    out = bytearray(b'%PDF-1.4\n')
    offsets = []
    for number, obj in enumerate(objects, 1):
        offsets.append(len(out))
        out += b'%d 0 obj\n' % number + obj + b'\nendobj\n'
    xref = len(out)
    out += b'xref\n0 %d\n0000000000 65535 f \n' % (len(objects) + 1)
    for offset in offsets:
        out += b'%010d 00000 n \n' % offset
    out += b'trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n' % (len(objects) + 1, xref)
    return bytes(out)

# έλεγχος στο localhost

def verify(env_path):
    env = dict(line.split('=', 1) for line in pathlib.Path(env_path).read_text(encoding='utf-8').splitlines()
               if '=' in line and not line.startswith('#'))
    standing = env.get('STANDING_USERS', 'true').strip().lower() != 'false'
    variables = {'baseUrl': 'http://localhost:8080', 'mailpitUrl': 'http://localhost:8025',
                 'adminEmail': 'admin@galaxis.local' if standing else env['ADMIN_EMAIL'].strip(),
                 'adminPassword': 'Admin12345!' if standing else env['ADMIN_PASSWORD'].strip(),
                 'password': 'Postman#2027', 'newPassword': 'Postman#2028'}
    secret = variables['adminPassword']

    def fill(text):
        return re.sub(r'\{\{(\w+)\}\}', lambda m: str(variables[m.group(1)]), text)

    def get(body, path):
        for part in path.split('.'):
            body = body[int(part)] if part.isdigit() else body[part]
        return body

    failures = 0
    for folder, _, steps in FOLDERS:
        print('--', folder)
        for s in steps:
            if s['pre'] and 'run' in s['pre']:
                variables['run'] = format(int(datetime.datetime.now().timestamp() * 1000), 'x')
            if s['pre'] and 'interviewAt' in s['pre']:
                variables['interviewAt'] = (datetime.datetime.now(datetime.timezone.utc)
                                            + datetime.timedelta(days=7)).isoformat().replace('+00:00', 'Z')
            if s['pre'] and 'vatNumber' in s['pre']:
                import random
                digits = [random.randrange(10) for _ in range(8)]
                total = sum(d * 2 ** (8 - i) for i, d in enumerate(digits))
                variables['vatNumber'] = ''.join(map(str, digits)) + str(total % 11 % 10)
            if s['pre'] and 'setTimeout' in s['pre']:
                time.sleep(1.5)
            headers = {}
            data = None
            if s['auth']:
                headers['Authorization'] = 'Bearer ' + variables[s['auth']]
            if s['body'] is not None:
                data = fill(raw_body(s['body'])).encode()
                headers['Content-Type'] = 'application/json'
            if s['form'] is not None:
                boundary = 'hfpostman' + uuid.uuid4().hex
                parts = []
                for key, value in s['form'].items():
                    if key in FILES:
                        parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{key}"; filename="{value}"\r\n'
                                     f'Content-Type: {CONTENT_TYPES[pathlib.Path(value).suffix]}\r\n\r\n'.encode() + (OUT / value).read_bytes() + b'\r\n')
                    else:
                        parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{key}"\r\n\r\n{value}\r\n'.encode())
                parts.append(f'--{boundary}--\r\n'.encode())
                data = b''.join(parts)
                headers['Content-Type'] = 'multipart/form-data; boundary=' + boundary
            request = urllib.request.Request(fill('{{' + s['base'] + '}}' + s['path']), data=data, method=s['method'],
                                             headers=headers)
            try:
                with urllib.request.urlopen(request) as response:
                    status, raw, response_headers = response.status, response.read(), response.headers
            except urllib.error.HTTPError as error:
                status, raw, response_headers = error.code, error.read(), error.headers
            problems = []
            if status != s['expect']:
                problems.append(f'status {status}, expected {s["expect"]}')
            body = None
            if not s['binary'] and raw and 'json' in (response_headers.get('Content-Type') or ''):
                body = json.loads(raw)
            disposition = 'inline' if s['binary'] == 'inline' else 'attachment'
            if s['binary'] and disposition not in (response_headers.get('Content-Disposition') or ''):
                problems.append('no ' + disposition)
            if not problems:
                for var, path in s['save'].items():
                    variables[var] = get(body, path)
                for path, value in s['check'].items():
                    expected = fill(value) if isinstance(value, str) else value
                    if get(body, path) != expected:
                        problems.append(f'{path} = {get(body, path)!r}, expected {expected!r}')
                if s['code'] and (body or {}).get('code') != s['code']:
                    problems.append(f'code {(body or {}).get("code")}, expected {s["code"]}')
                if s['mail_code']:
                    found = re.search(r'\b[0-9]{5}\b', ((body or {}).get('messages') or [{}])[0].get('Snippet', ''))
                    if found:
                        variables[s['mail_code']] = found.group(0)
                    else:
                        problems.append('no 5-digit code in the email')
            report = ('PASS ' if not problems else 'FAIL ') + s['name'] + ('' if not problems else '  ' + '; '.join(problems))
            print(report.replace(secret, '***'))
            failures += bool(problems)
    print('failures:', failures)
    sys.exit(1 if failures else 0)

if MODE == 'write':
    write()
elif MODE == 'verify':
    verify(sys.argv[2] if len(sys.argv) > 2 else REPO / '.env')
