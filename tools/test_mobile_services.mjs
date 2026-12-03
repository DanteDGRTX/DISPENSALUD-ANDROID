// Explicit local integration: named Firebase emulator accounts, isolated Django data and optional live AI.
import assert from 'node:assert/strict';
import {spawn,spawnSync} from 'node:child_process';
import {openSync,closeSync,existsSync,readFileSync} from 'node:fs';
import {mkdir,writeFile} from 'node:fs/promises';
import net from 'node:net';
import {resolve,dirname} from 'node:path';
import {fileURLToPath} from 'node:url';

const root=resolve(dirname(fileURLToPath(import.meta.url)),'..');
const args=process.argv.slice(2),value=name=>args[args.indexOf(name)+1];
assert(args.includes('--web-root')&&args.includes('--serial'),'Provide --web-root and --serial explicitly.');
const webRoot=resolve(value('--web-root')),serial=value('--serial'),live=args.includes('--live-ai');
assert(/^emulator-\d+$/.test(serial),'Only an explicit Android emulator is allowed.');
const output=args.includes('--output')?resolve(value('--output')):resolve(root,'build/mobile-audit/services');await mkdir(output,{recursive:true});
const sdk=process.env.ANDROID_SDK_ROOT??resolve(process.env.LOCALAPPDATA??'', 'Android/Sdk');
const adb=resolve(sdk,'platform-tools',process.platform==='win32'?'adb.exe':'adb');
const python=resolve(webRoot,process.platform==='win32'?'web/.venv/Scripts/python.exe':'web/.venv/bin/python');
const firebase=resolve(webRoot,'web/node_modules/firebase-tools/lib/bin/firebase.js');
assert(existsSync(python)&&existsSync(firebase),'Prepare Python and npm dependencies in the web repository.');
const processes=[],logs=[];
function start(command,parameters,env,label,cwd=webRoot) {
  const log=openSync(resolve(output,label+'.log'),'w');logs.push(log);
  const child=spawn(command,parameters,{cwd,env,windowsHide:true,stdio:['ignore',log,log]});processes.push(child);return child;
}
async function stop(child) {
  if(!child?.pid||child.exitCode!==null)return;
  if(process.platform==='win32')await new Promise(done=>spawn('taskkill.exe',['/PID',String(child.pid),'/T','/F'],{windowsHide:true,stdio:'ignore'}).once('exit',done));
  else child.kill('SIGTERM');
}
const command=(parameters)=>{
  const result=spawnSync(adb,['-s',serial,...parameters],{encoding:'utf8',windowsHide:true,timeout:180000});
  assert.equal(result.status,0,result.stderr||result.stdout);return result.stdout;
};
async function free(port) {
  const occupied=await new Promise(done=>{
    const socket=net.connect(port,'127.0.0.1');socket.once('connect',()=>{socket.destroy();done(true);});socket.once('error',()=>done(false));
  });assert(!occupied,`Port ${port} is occupied; no existing service will be reused or stopped.`);
}
async function ready(url) {
  for(let attempt=0;attempt<180;attempt++) {
    try {const r=await fetch(url,{signal:AbortSignal.timeout(1500)});if(r.status<500)return;}catch{}
    await new Promise(done=>setTimeout(done,500));
  }throw new Error('Local service did not start: '+url);
}
try {
  await Promise.all([8004,8089,9098].map(free));
  assert.equal(command(['shell','getprop','sys.boot_completed']).trim(),'1');
  const env={...process.env,JAVA_HOME:process.env.JAVA_HOME??'C:/Program Files/Android/Android Studio/jbr',PYTHONUTF8:'1',PYTHONUNBUFFERED:'1'};
  env.PATH=resolve(env.JAVA_HOME,'bin')+(process.platform==='win32'?';':':')+(env.PATH??env.Path??'');
  if(process.platform==='win32')delete env.Path;
  delete env.GOOGLE_APPLICATION_CREDENTIALS;delete env.DATABASE_URL;
  start(process.execPath,[firebase,'emulators:start','--config',resolve(webRoot,'web/firebase.test.json'),'--project','demo-dispensalud-web','--only','auth,firestore'],env,'emulators');
  await Promise.all([ready('http://127.0.0.1:8089/'),ready('http://127.0.0.1:9098/')]);
  const serverEnv={...env,DJANGO_DEBUG:'1',DJANGO_SETTINGS_MODULE:'config.settings',DJANGO_DATA_DIR:resolve(output,'server-data-'+Date.now()),
    DJANGO_ALLOWED_HOSTS:'127.0.0.1,localhost',DISPENSALUD_FIREBASE_EMULATORS:'1',DISPENSALUD_DEVICES_ENABLED:'1',
    FIRESTORE_EMULATOR_HOST:'127.0.0.1:8089',FIREBASE_AUTH_EMULATOR_HOST:'127.0.0.1:9098',GCLOUD_PROJECT:'demo-dispensalud-web',
    DISPENSALUD_AI_ENABLED:live?'1':'0',DISPENSALUD_AI_LOCAL_CONFIG:'0',GEMINI_API_KEY:''};
  if(live) {
    const privatePath=resolve(webRoot,'data/ai.local.json');
    const config=existsSync(privatePath)?JSON.parse(readFileSync(privatePath,'utf8')):{};
    serverEnv.GEMINI_API_KEY=process.env.GEMINI_API_KEY??config.apiKey??'';
    serverEnv.DISPENSALUD_AI_MODEL=process.env.DISPENSALUD_AI_MODEL??config.model??'gemini-3.5-flash-lite';
    assert(serverEnv.GEMINI_API_KEY.length>=16,'Configure a private server credential or GEMINI_API_KEY; no simulated inference is used.');
  }
  const migration=spawnSync(python,['web/manage.py','migrate','--noinput'],{cwd:webRoot,env:serverEnv,encoding:'utf8',windowsHide:true});
  await writeFile(resolve(output,'migrations.log'),migration.stdout+ migration.stderr);
  assert.equal(migration.status,0,'Isolated test database migration failed.');
  start(python,['web/manage.py','runserver','127.0.0.1:8004','--noreload'],serverEnv,'django');
  await ready('http://127.0.0.1:8004/salud/');
  for(const port of [8004,8089,9098])command(['reverse','tcp:'+port,'tcp:'+port]);
  command(['install','-r',resolve(root,'app/build/outputs/apk/debug/app-debug.apk')]);
  command(['install','-r',resolve(root,'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk')]);
  const testClass='com.dante.dispensalud.MobileServicesFlowTest';
  // Do not count an assumption-skipped live inference as a passed service test.
  const selected=live?testClass:[testClass+'#deviceCreationUsesActualApiAndForeignAccountIsDenied',
    testClass+'#photoViewModelConfirmsActualUploadsAndKeepsTheLegacyFile'].join(',');
  const runArgs=['shell','am','instrument','-w','-e','class',selected,'-e','mobileLocalServices','true'];
  if(live)runArgs.push('-e','careSummaryLive','true');
  runArgs.push('com.dante.dispensalud.test/androidx.test.runner.AndroidJUnitRunner');
  const result=command(runArgs);await writeFile(resolve(output,'instrumentation.log'),result);
  const expectedTests=live?3:2;
  assert(result.includes(`OK (${expectedTests} tests)`),result);
  const device=JSON.parse(command(['shell','run-as','com.dante.dispensalud','cat','cache/mobile-device-result.json']));
  const summary=live?JSON.parse(command(['shell','run-as','com.dante.dispensalud','cat','cache/mobile-live-summary-result.json'])):null;
  const photos=JSON.parse(command(['shell','run-as','com.dante.dispensalud','cat','cache/mobile-photo-result.json']));
  const tests={executed:expectedTests,passed:expectedTests,skipped:0,liveAiSelected:live};
  await writeFile(resolve(output,'result.json'),JSON.stringify({tests,device,summary,photos,productionDataChanged:false},null,2));
  console.log(JSON.stringify({tests,device,summary,photos,productionDataChanged:false}));
}finally {
  for(const port of [8004,8089,9098])spawnSync(adb,['-s',serial,'reverse','--remove','tcp:'+port],{windowsHide:true,stdio:'ignore'});
  for(const child of processes.reverse())await stop(child);
  for(const log of logs)closeSync(log);
}
