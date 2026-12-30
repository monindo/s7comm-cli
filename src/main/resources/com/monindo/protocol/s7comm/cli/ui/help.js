// The help of the page, in one place: the panel of each view, the notes of the terms, and what to do after a failure.

/** The likely causes that the program gives with a failure, in the words of the person. */
const CAUSES = {
  PUT_GET_OFF: 'The CPU does not permit PUT/GET communication. Permit it in the protection settings of the CPU, or read by name.',
  OPTIMIZED_BLOCK: 'A data block with optimized access has no addresses. Read it by name, or turn the optimized access of the block off.',
  BLOCK_MISSING: 'The block is not in the CPU. Check its number, and that the program was loaded.',
  OFFSET_PAST_END: 'The address is after the end of the data block or of the area. Check the offset and the size.',
  WRITE_PROTECTED: 'The program or the CPU protects this value against writes.',
  WRONG_RACK_OR_SLOT: 'The rack, the slot or the TSAPs are not those of the CPU. Open Connection, and press Find the slot.',
  NO_FREE_CONNECTION: 'All connections of the CPU can be in use. Close another client, or reserve more connections in the CPU.',
  PROTECTION_LEVEL: 'The protection level of the CPU refuses this without a password.',
  WRONG_PASSWORD: 'The password is not that of the CPU. Set the right one in S7_PASSWORD, and start the program again.',
  WRONG_TEXT_LENGTH: 'The length of the text in the address is not the one that the program declares. Give it as STRING[20].',
  PASSWORD_MISSING: 'The CPU needs a password. Set it in S7_PASSWORD in the environment, and start the program again.',
  CERTIFICATE_NOT_TRUSTED: 'Nobody compared the certificate of this CPU. Open the tab Values, and compare it with the project.',
  JAVA_TOO_OLD: 'The firmware of this CPU needs Java 25 or later for the password.',
  PROGRAM_CHANGED: 'The program of the CPU was changed. Read the names again, and check the data types.'
};

/** What a view adds when the program gives no cause. */
const BY_VIEW = {
  'device/values': 'An S7-1200 or S7-1500 can refuse a read by address. Read the value by name.',
  'device/program': 'Some CPUs do not list their blocks by address. The names of an S7-1200 or S7-1500 are in the tab Values.',
  simulate: 'Another program can use the port. Choose another port, or 0 for a free one.',
  'settings/agent': 'Check that the directory of the agent can be written.'
};

/** What the person sees, for each failure that the help names. */
const SEEN = { 2: 'What you entered is not valid', 3: 'No answer', 4: 'The CPU refuses', 5: 'Refused, and nothing was sent', PUT_GET_OFF: 'The CPU refuses each read by address',
  OPTIMIZED_BLOCK: 'One data block is refused', BLOCK_MISSING: 'The block does not exist', OFFSET_PAST_END: 'The address does not exist', WRITE_PROTECTED: 'The write is refused',
  WRONG_RACK_OR_SLOT: 'The CPU closes the connection', NO_FREE_CONNECTION: 'The CPU takes no more connections', PROTECTION_LEVEL: 'The CPU asks for a higher right',
  PASSWORD_MISSING: 'The CPU asks for a password', CERTIFICATE_NOT_TRUSTED: 'The certificate is not trusted', PROGRAM_CHANGED: 'The program of the CPU is another one' };
export const seen = (f) => SEEN[(f.hints || [])[0]] || SEEN[f.code] || 'It fails';

/**
 * What to do after a failure: the likely causes of the program first, then the usual ones of the kind of failure.
 * The same sentences fill "When it fails" of the help panel.
 */
export function advice(failure, view) {
  const f = failure || {};
  const known = (f.hints || []).map((x) => CAUSES[x]).filter(Boolean);
  if (known.length) {
    return known;
  }
  const text = String(f.error || '');
  if (/later|already|at one time/.test(text) && /wait|tasks|follow/.test(text)) {
    return ['The page does several things at once already. Wait for one to end, or stop one in Activity.'];
  }
  if (f.code === 5 || /read-only|only reads/.test(text)) {
    return ['A safety rule of this program refused it. Nothing was sent.'];
  }
  if (f.code === 3 || /no answer|timed out|timeout|unreachable/.test(text)) {
    return ['Check the address, the cable and the network. A firewall must let the TCP port of the CPU through, 102 by default.'];
  }
  if (f.code === 2) {
    return ['Check what you entered. The message names the part that is wrong.'];
  }
  if (f.code === 4) {
    return [BY_VIEW[view] || BY_VIEW[String(view).split('/')[0]] || 'The CPU answered, and refused. Check its protection settings, and the settings in Connection.'];
  }
  return BY_VIEW[view] ? [BY_VIEW[view]] : [];
}

/** Terms: one explanation for each, wherever the term stands: a title, a text, and an example when one helps. */
export const TERMS = {
  site: ['Site', 'The CPUs of one place, for example of one customer, with their names and settings. It is one file of this computer, a site profile.', 'plant-3'],
  defaultSite: ['The site of each start', 'The page and the command line open this site without a question. An AI agent never takes it: its own configuration names its site.'],
  siteLock: ['Lock of the site', 'The profile then refuses every change of its CPUs, from the page, the command line and an agent. The page cannot take the lock away: a person changes the file.'],
  host: ['Address', 'The IP address or the host name of the CPU. The page reaches only the CPUs that you name: it never searches a network.', '192.0.2.10'],
  port: ['Port', 'The TCP port of the CPU. A real CPU listens on 102. A simulated CPU of this computer often has another one.', '102'],
  rack: ['Rack', 'The rack that holds the CPU. It is 0 for nearly every installation.', '0'],
  slot: ['Slot', 'The place of the CPU in its rack: 1 for most S7-1200 and S7-1500, 2 for an S7-300. Find the slot tries them for you.', '2'],
  type: ['Kind of connection', 'How the page presents itself to the CPU: as a programming device (pg), an operator panel (op) or a basic '
    + 'connection. A CPU can keep some connections for each kind. Try another kind when the CPU has none free.', 'pg'],
  tsaps: ['TSAPs', 'Two numbers that name both ends of the connection, for example 03.00,02.00. An S7-200 or a LOGO! needs its own. '
    + 'They replace the rack, the slot and the kind of connection.', '03.00,02.00'],
  timeout: ['Time to wait', 'How long the page waits for an answer: 3 s by address and 5 s by name, from 50 ms to 1 minute. '
    + 'Raise it for a slow link.', '500ms'],
  byAddress: ['By address', 'The classic way, S7comm: a value is a place in the memory, such as DB1.DBD4:REAL. Every S7 CPU family has it. '
    + 'An S7-1200 or S7-1500 permits it only with PUT/GET communication, and never for a data block with optimized access.', 'DB1.DBD4:REAL'],
  byName: ['By name', 'The way of an S7-1200 or S7-1500, S7comm-plus: a value is a name of the project, such as Tank.level. '
    + 'It reads data blocks with optimized access too. It uses TLS, so the page needs the certificate of the CPU.', 'Tank.level'],
  certificate: ['Certificate', 'It proves that you talk to the same CPU as before. Compare its SHA-256 with the one in the project of the CPU '
    + 'before you trust it. The page keeps your answer until the program ends, and stores it nowhere.'],
  authority: ['Certificate authority', 'The authority of the project signs the certificate of each CPU. With it, the page trusts each of '
    + 'these CPUs without a comparison.'],
  weakestSecurity: ['Weakest protection', 'An S7-1200 before firmware V4.3 and an S7-1500 before V2.9 have no TLS. Then everybody on the '
    + 'network can read the session, and an attacker can take the place of the CPU. Allow it only on a separate network. '
    + 'The page always tries TLS first.'],
  publicKey: ['Public key', 'A CPU without TLS proves who it is with a key of its family. Give it when the program does not know the key '
    + 'of this CPU.'],
  user: ['User', 'A CPU with user names needs one with the password.'],
  password: ['Password', 'The page has no field for a password: other programs of this computer could read it. Set S7_PASSWORD in the '
    + 'environment before you start the program. An S7-1500 from firmware V3.1 and an S7-1200 from V4.7 need Java 25 for it.'],
  anomalyReports: ['Protocol reports', 'When a CPU answers against the protocol, the terminal of the program shows a report. '
    + 'It has no values and no addresses. You can send it to the project.'],
  protection: ['Protection level', 'What the CPU permits without a password. A higher level refuses more: writes first, then reads.'],
  pdu: ['Message length', 'The longest message that the CPU accepts, in octets. A long read is cut into several messages.'],
  state: ['State', 'RUN: the CPU runs its program. STOP: the program does not run.'],
  clock: ['Clock', 'The time of the CPU. By address it has no time zone: compare it with the local time of the installation.'],
  stop: ['Stop', 'A stop ends the control of the process at once. Make sure that nobody is in danger, and that you may do it.'],
  warm: ['Warm restart', 'Starts the program again. The machine can start.'],
  cold: ['Cold restart', 'Starts the program again with its first data. It deletes the retentive data for good: nothing puts it back.'],
  typed: ['Address with its type', 'DB1.DBD4:REAL is the data block 1, the double word at the octet 4, read as a REAL. '
    + 'Other forms: DB1.DBX0.0 for a bit, DB1.DBW0:INT, DB1.DBB10:STRING[20], M10.2 and MW10:INT for markers, I0.0 and Q0.0 for inputs '
    + 'and outputs. A name of the site profile works too.', 'DB1.DBB10:STRING[20]'],
  live: ['Live', 'The page reads the listed values again and again, and shows each change. It stops by itself after the longest time.'],
  interval: ['Interval', 'The time between two reads, for example 500ms or 2s. A short interval loads the CPU and the network.', '2s'],
  subscribe: ['Changes from the CPU', 'The CPU sends each change itself, so the page does not read again and again. Only some CPUs can do '
    + 'it, for example an S7-400, and only for data blocks.'],
  uncheckedProgram: ['Without the check of the program', 'By name, the CPU can check that a variable is still the same one after a change '
    + 'of the program. This works for a member that stands directly in a data block. For a member of a structure, an array or a tag, the '
    + 'write needs this choice. If somebody loads another program at that moment, the value can go to another variable.'],
  snapshot: ['Snapshot', 'A file with the identity and the values of a CPU at one time. The values come from several messages: they are '
    + 'not of one instant.'],
  dataBlocks: ['Data blocks in full', 'Reads each data block from its first to its last octet, also what has no name. '
    + 'The CPU must be able to list its blocks.'],
  session: ['Session', 'One run of a command, or one task of this page. A way back takes all the writes of one session.'],
  splitWrites: ['Values of several messages', 'A long value does not fit in one message. If the connection breaks between two of them, '
    + 'the CPU holds a part of the value.'],
  classicPassword: ['Password by address', 'S7comm does not protect the password: everybody on the network can read it. '
    + 'Check it only on a separate network.'],
  blockType: ['Kinds of blocks', 'OB: organization block, the entry of the program. FC and FB: functions and function blocks. '
    + 'DB: data block. SFC and SFB: functions of the system. SDB: data of the system.'],
  bind: ['Address of this computer', '127.0.0.1 lets only programs of this computer connect. Another address opens the simulated CPU '
    + 'to the network: keep it on a network that only trusted devices can reach.', '127.0.0.1'],
  allowWrites: ['Writes of clients', 'A simulated CPU refuses every write, until you permit them. S7comm does not tell who sent a write.'],
  metrics: ['Metrics', 'Figures of the server for a monitoring system, over HTTP. They have the names of your values, no authentication '
    + 'and no encryption: name who may read them.', '127.0.0.1:9464'],
  watchConfig: ['Load again', 'The server takes the file again when it changes.'],
  scope: ['For', 'This project: the directory where the program started. This user: your home directory, for all your projects.'],
  force: ['Replace', 'The page keeps a file of a skill that you changed. With this choice, it replaces the file.']
};

const READS = 'reads only';
const CHANGES = 'changes the CPU';
const PAGE = 'this computer';

/**
 * The panel of each view and tab: what you see, what you can do, good to know. "When it fails" comes from advice().
 * An action is [what, its effect, how to take it back or a note].
 */
export const TOPICS = {
  'site/cpus': {
    title: 'The CPUs of the site',
    see: ['Each CPU that you named: in the site profile, on the command line, or with Add a CPU.',
      'Its product, firmware and state appear after the first read. A row without them was not read yet.'],
    can: [['Read all', READS, 'One read of the identity and the state of each CPU.'],
      ['Read all and save the values', READS, 'Also saves one snapshot of the named values of each CPU.'],
      ['Add a CPU', PAGE, 'It stays for this tab of the browser. Save as a site, or Add to the site, keeps it for good.'],
      ['Start a simulated CPU', PAGE, 'Without a CPU yet: a simulated one on this computer, to try the page. It refuses writes unless you tick the box.'],
      ['Open a CPU', READS, 'Press its row, or Enter on it.']],
    know: ['The page never searches a network. Trying each address of a network can disturb an installation.',
      'An S7-1200 or S7-1500 can refuse its identity by address. With its certificate in the site profile, the page reads it by name.',
      'A site names CPUs, addresses and variables. The button of the site, in the bar, changes the site.'],
    fails: [{ code: 3 }, { hints: ['WRONG_RACK_OR_SLOT'] }]
  },
  'site/choose': {
    title: 'Choose a site',
    see: ['The sites of this computer, the last one first. The page connects to nothing before you choose.'],
    can: [['Open a site', PAGE, 'The page then works with the CPUs, the names and the settings of its profile.'],
      ['Work without a site', PAGE, 'You name each CPU yourself. Save as a site keeps them later.'],
      ['Add a site', PAGE, 'Makes a profile, a file of this computer. It shows what it writes, and asks.'],
      ['Open this site at each start', PAGE, 'The page and the command line then take this site without a question.']],
    know: ['A computer on the network of one customer never sends a request for the CPUs of another one.', 'The list is in one private file. Settings, This session, can empty it.'],
    fails: [{ code: 2 }]
  },
  'site/report': {
    title: 'Site report',
    see: ['One line for each CPU: what it is, its state, its protection, and which way it answers.'],
    can: [['Make the site report', READS, 'Reads the identity and the state of each CPU. It reaches only the CPUs that you named.'],
      ['Also save the values', READS, 'Adds one snapshot of the named values of each CPU.'],
      ['Save the report', PAGE, 'A file for a spreadsheet. It has the addresses of the CPUs: know who reads it.']],
    know: ['A CPU with its own connection settings is read alone, and is in the report too.', 'A CPU that does not answer stays in the report, with its reason.'],
    fails: [{ code: 3 }, { hints: ['WRONG_RACK_OR_SLOT'] }]
  },
  'checks/setup': {
    title: 'Check the setup',
    see: ['Whether this computer is ready: Java, the directories of the program, the site profile, and the way to each CPU.',
      'A CPU has one line by address, and one by name when the profile has its certificate.'],
    can: [['Check the setup', READS, 'It opens one connection to each CPU of the profile, and reads nothing else.']],
    know: ['An S7-1200 or S7-1500 can fail by address and pass by name: this is usual.',
      'A change needs the audit trail. The check tells when its directory cannot be written.'],
    fails: [{ hints: ['WRONG_RACK_OR_SLOT'] }, { hints: ['NO_FREE_CONNECTION'] }, { code: 3 }]
  },
  'settings/session': {
    title: 'This session',
    see: ['Each setting that the page works with, and where it comes from: the start, the site profile, or this session.', 'What the next start opens, and what the page keeps until then.'],
    can: [['Use it now', PAGE, 'Changes the setting until the program ends.'], ['Save to the site', PAGE, 'Writes the settings to the profile. It shows what it writes, and asks.'],
      ['Use the profile again', PAGE, 'Forgets the settings of this session.'], ['Forget the last sites and devices', PAGE, 'Empties the list. The profiles and the trail of changes stay.']],
    know: ['A lock of the start counts for each site of the run. The page never takes a lock away.', 'The file of the page has names of sites and addresses of CPUs. It has no value, no password and no certificate.'],
    fails: [{ code: 2 }]
  },
  'settings/profiles': {
    title: 'Site profiles',
    see: ['The profiles of this computer. Press one to check it, and to see its CPUs and its settings.'],
    can: [['Open', PAGE, 'Changes the site of the page. The live values stop, and a plan that waits is dropped.'], ['Add a site', PAGE, 'Makes a profile. It shows what it writes, and asks.'],
      ['Save', PAGE, 'Changes the settings of the profile, and keeps the rest of the file.'], ['Delete', PAGE, 'Deletes the file, after a question. The trail of changes stays.']],
    know: ['A profile is one JSON file in the directory that this tab shows.', 'A read-only profile does not change here. A person removes its lock in the file.',
      'A profile lists what an AI agent may write. The page shows the list, and never changes it.'],
    fails: [{ code: 2 }, { code: 5 }]
  },
  'device/overview': {
    title: 'One CPU',
    see: ['What the CPU is: product, firmware, serial number, and the names of the project.',
      'How it is: its state, its protection and its clock.',
      'The two ways to it, by address and by name, and what each one gives or refuses.'],
    can: [['Read again', READS, 'Reads the identity and the state over each way that works, then the values of the list.'],
      ['Connection', PAGE, 'The port, the slot and the security of the session. A change forgets what the page read.'],
      ['Set the clock…', CHANGES, 'No way back: set it again.'],
      ['Stop the CPU…', CHANGES, 'It ends the control of the process at once. A restart starts it again.'],
      ['Warm restart… and Cold restart…', CHANGES, 'No way back. A cold restart deletes the retentive data for good.']],
    know: ['S7comm reads by address, and every S7 family has it. S7comm-plus reads by name, on an S7-1200 or S7-1500.',
      'A stop, a restart and the clock ask for the name of the CPU: type it as the question shows it.',
      'The clock by address has no time zone.',
      'Each change goes to the audit trail, with its result.'],
    fails: [{ hints: ['WRONG_RACK_OR_SLOT'] }, { hints: ['PUT_GET_OFF'] }, { hints: ['CERTIFICATE_NOT_TRUSTED'] }, { code: 3 }]
  },
  'device/values': {
    title: 'Values of the CPU',
    see: ['Your list of values: those of the site profile, and those that you add.',
      'Each value with its type, when it was read, and a small trend while Live is on.',
      'Press a row for its detail: a larger trend, how it is read, and Write.'],
    can: [['Add', READS, 'An address with its type, or a name. One read checks it first, so a wrong one stays out.'],
      ['Browse the names', READS, 'The variables of an S7-1200 or S7-1500, as a tree. Press one to add it.'],
      ['Read again', READS, 'At the top of the CPU: one read of the CPU and of the whole list.'],
      ['Live', READS, 'Reads again and again, and marks each change. It ends when you switch it off, after its longest time, or with the page.'],
      ['Write…', CHANGES, 'The page shows the value now and the new one, then asks. Way back: Undo, in Changes.'],
      ['Save CSV', PAGE, 'The values that Live collected, with their times.']],
    know: ['DB1.DBD4:REAL is the data block 1, the double word at the octet 4, read as a REAL.',
      'The page sends nothing when the value in the CPU changed after the question.',
      'A write by name of a member of a structure, an array or a tag needs one more choice: the CPU cannot check its program for it.',
      'An output moves equipment. Know what a value does before you write it.'],
    fails: [{ hints: ['PUT_GET_OFF'] }, { hints: ['OPTIMIZED_BLOCK'] }, { hints: ['BLOCK_MISSING'] }, { hints: ['OFFSET_PAST_END'] },
      { hints: ['WRITE_PROTECTED'] }, { hints: ['PASSWORD_MISSING'] }]
  },
  'device/program': {
    title: 'Blocks of the program',
    see: ['The blocks in the CPU: their kind, their number and their language.', 'The names of the data blocks, when the CPU gives them by name.'],
    can: [['Read again', READS, 'Lists the blocks, of all kinds or of one.'],
      ['Save a block', READS, 'A copy of the block as the CPU holds it, in a file of your browser.']],
    know: ['OB: organization block. FC and FB: functions and function blocks. DB: data block. SFC, SFB and SDB belong to the system.',
      'The page loads no block into a CPU.',
      'A saved block is in the format of the CPU. It is not the source of the project.'],
    fails: [{ code: 4, view: 'device/program' }, { hints: ['PROTECTION_LEVEL'] }]
  },
  'device/checks': {
    title: 'Checks of the CPU',
    see: ['How this program works with your CPU: each function that reads, over both ways, with its result.',
      'A report of the run, to save.'],
    can: [['Run', READS, 'It changes no value and no configuration. It opens subscriptions for some seconds.'],
      ['Review the writes…', CHANGES, 'For a test bench only. Each value that you name changes for a moment, then goes back.'],
      ['Save report', PAGE, 'The report has the address, the names and the values of the CPU. The page sends it to nobody.']],
    know: ['Passed: the answer is correct. Variant: the CPU needs a known variant, and the program works with it. '
      + 'Not applicable: the CPU does not have the function.',
      'A check that passes does not prove that a value is correct. Compare some values with a tool that you trust.',
      'The page cannot recognize a safety program. Never name its data for the writes.',
      'After a write without an answer, a value can still change. The result then stays on every view until you read it.'],
    fails: [{ hints: ['CERTIFICATE_NOT_TRUSTED'] }, { hints: ['PASSWORD_MISSING'] }, { code: 3 }]
  },
  'compare/snapshots': {
    title: 'Snapshots and differences',
    see: ['The snapshots of this run, and those that you opened.', 'What changed between two of them, or between one and the CPU now.'],
    can: [['Take a snapshot', READS, 'Saves the identity and the values. Choose what it reads.'],
      ['Compare with the CPU now', READS, 'Reads the same values again, and lists each difference.'],
      ['Compare two snapshots', PAGE, 'It reaches no CPU.'],
      ['Upload…', PAGE, 'Opens a snapshot file of your computer.']],
    know: ['The values of a snapshot come from several messages: they are not of one instant.',
      'A snapshot is by address or by name. The page compares it over the same way.',
      'The files end with the program. Save what you need.',
      'A simulated CPU can start with the values of a snapshot.'],
    fails: [{ hints: ['PUT_GET_OFF'] }, { code: 3 }]
  },
  watch: {
    title: 'Watch',
    see: ['The lists of values of all your CPUs, in one place.', 'A trend for each number and each boolean, on its own scale.'],
    can: [['Live', READS, 'Reads the values of every CPU again and again.'],
      ['Add values', READS, 'Open the CPU, and add them in its tab Values. They appear here.'],
      ['Save CSV', PAGE, 'The collected values of all CPUs, with their times.']],
    know: ['A value holds until the next one: the line of a trend has steps.',
      'The page keeps the last 3600 values of each row.',
      'The interval and the longest time are the same for every CPU.',
      'Live ends when you close the page.'],
    fails: [{ hints: ['PUT_GET_OFF'] }, { hints: ['NO_FREE_CONNECTION'] }, { code: 3 }]
  },
  'checks/plan': {
    title: 'Checkout plans',
    see: ['A plan: the steps that check a new installation, over one CPU or more.', 'The result of each step, and the reports.'],
    can: [['Upload…', PAGE, 'Opens a plan of your computer. It runs nothing.'],
      ['Run…', CHANGES, 'Reads every value first, then asks one time for all the writes. Each step puts its value back.'],
      ['Stop', CHANGES, 'Ends the run, and puts the value of the current step back.'],
      ['Save report', PAGE, 'As text for people, or as JUnit for a build server.']],
    know: ['A test write moves real equipment. Make sure that nobody is near it, and that the process permits the write.',
      'Passed: the value is the expected one. Failed: it is another one. Error: no comparison took place, or a value is not back.',
      'A step names a CPU of the site profile. By name, the profile needs the certificate of the CPU.',
      'After a run that was stopped, Undo in Changes takes back each value that the plan left changed.'],
    fails: [{ code: 2 }, { code: 5 }]
  },
  simulate: {
    title: 'Simulated CPUs',
    see: ['The simulated CPUs that this page started, with what they print.', 'What you can start: a CPU by address, a CPU by name, or a prepared configuration.'],
    can: [['Start', PAGE, 'The simulated CPU listens on this computer. It ends with the program, or with Stop.'],
      ['Open as a CPU', PAGE, 'Adds it to the CPUs of the page, with its port and its certificate.'],
      ['Check', PAGE, 'Reads a configuration and its sources. It starts nothing.']],
    know: ['A simulated CPU refuses every write and every stop, until you permit them.',
      'It listens on 127.0.0.1 unless you give another address. Then other computers can connect.',
      'It can start with the values of a snapshot of a real CPU.',
      'The page runs only the configurations that the start of the program named.'],
    fails: [{ code: 4, view: 'simulate' }]
  },
  changes: {
    title: 'Changes',
    see: ['The audit trail of this computer: each change that this program sent to a CPU, with its result.',
      'From this page, from the command line, and from an AI agent.'],
    can: [['Undo…', CHANGES, 'Writes the values before back, for all the writes of one session. The page asks first.'],
      ['Changes of', PAGE, 'Shows the changes of one CPU, or of all of them.'],
      ['Undo the last change…', CHANGES, 'The same, for the newest session that wrote a value.']],
    know: ['Each change has a line before it and a line with its result. Without the first line, the program sends nothing.',
      'Undo refuses when the CPU holds another value now.',
      'A stop, a start and the clock have no value before.',
      'No answer: the CPU can hold the new value, or not. Read the value before you decide.',
      'The audit trail is a file of this computer. Changes from other computers are not in it.',
      'This is the only way back for a write of an AI agent.'],
    fails: [{ code: 5 }, { hints: ['PROGRAM_CHANGED'] }, { code: 3 }]
  },
  'settings/agent': {
    title: 'AI agents',
    see: ['How an AI agent uses this program, and the skills that teach it to do so safely.'],
    can: [['Copy the configuration', PAGE, 'For the settings of the agent. The agent starts the program itself.'],
      ['Review the files…', PAGE, 'Installs, updates or removes skills. The page shows each file first.']],
    know: ['Without a choice of yours, an agent only reads.', 'With a site profile, the agent reaches only the CPUs of the profile, and writes only what it lists.',
      'The page keeps a skill file that you changed.'],
    fails: [{ code: 4, view: 'settings/agent' }]
  },
  'settings/terminal': {
    title: 'The command line',
    see: ['Every command of the program, with its arguments.', 'A script that lets Bash and Zsh complete them.'],
    can: [['Find', PAGE, 'A command or an option, by a part of its name or of its text.'], ['Save the script', PAGE, 'Then load it in the start file of your shell.']],
    know: ['Each result of the page has the line Command line: the same request for a terminal, ready to copy.',
      'A command line never holds a password.'],
    fails: []
  },
  'settings/about': {
    title: 'About',
    see: ['The versions of the program and of its libraries, the licence, and the third-party software of this page.'],
    can: [],
    know: ['The page listens on this computer only, and loads nothing from the Internet.', 'Its address holds the key of the session: do not share it.'],
    fails: []
  }
};

/** The keys of the page. */
export const KEYS = [['/', 'Filter the list'], ['Ctrl+K', 'Search'], ['?', 'This help'], ['Esc', 'Close a pane or a dialog'],
  ['↑ ↓ Enter', 'Move in a list, and open']];

/** The topic of a place of the page: its key, then its text. A view can have one topic for all its tabs. */
export function topic(route) {
  const key = route.view + (route.tab ? '/' + route.tab : '');
  return [key, TOPICS[key] || TOPICS[route.view] || TOPICS['site/cpus']];
}
