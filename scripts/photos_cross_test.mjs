// Windows orchestrator: real Android instrumentation + real browser, local emulators only.
import assert from 'node:assert/strict';
import {spawn,spawnSync} from 'node:child_process';
import {readFile,writeFile,mkdir} from 'node:fs/promises';
import {resolve,dirname} from 'node:path';
import {fileURLToPath} from 'node:url';
import {createRequire} from 'node:module';
const android=resolve(dirname(fileURLToPath(import.meta.url)),'..');
const web=process.env.DISPENSALUD_WEB??'D:/dispensalud-web/web';
const require=createRequire(resolve(web,'package.json'));
const {chromium,expect}=require('@playwright/test');
const adb=process.env.ADB??'C:/Users/Admin/AppData/Local/Android/Sdk/platform-tools/adb.exe';
const device=process.env.ANDROID_SERIAL??'emulator-5554';
const pkg='com.dante.dispensalud',base='http://localhost:8004';
const output=resolve(android,'build/photos-cross');await mkdir(output,{recursive:true});
assert(process.env.FIRESTORE_EMULATOR_HOST,'Run through local firebase emulators:exec');
const command=(args,check=true)=>{const result=spawnSync(adb,['-s',device,...args],{windowsHide:true,encoding:'utf8'});if(check)assert.equal(result.status,0,result.stderr);return result;};
let server,browser,instrumentation,logs='';
try{
  for(const port of [8004,9098,8089])command(['reverse','tcp:'+port,'tcp:'+port]);
  command(['install','-r',resolve(android,'app/build/outputs/apk/debug/app-debug.apk')]);
  // A synthetic private marker demonstrates that install -r preserves app data.
  const marker='photo-upgrade-'+crypto.randomUUID()+'.txt';await writeFile(resolve(output,marker),'FICTITIOUS-UPGRADE-FIXTURE');
  command(['push',resolve(output,marker),'/data/local/tmp/'+marker]);command(['shell','run-as',pkg,'mkdir','-p','files']);command(['shell','run-as',pkg,'cp','/data/local/tmp/'+marker,'files/'+marker]);
  command(['install','-r',resolve(android,'app/build/outputs/apk/debug/app-debug.apk')]);
  assert.equal(command(['shell','run-as',pkg,'cat','files/'+marker]).stdout.trim(),'FICTITIOUS-UPGRADE-FIXTURE');
  command(['install','-r',resolve(android,'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk')]);
  server=spawn(resolve(web,'.venv/Scripts/python.exe'),['manage.py','runserver','127.0.0.1:8004','--noreload'],{cwd:web,windowsHide:true,stdio:'ignore',env:{...process.env,DJANGO_DEBUG:'1',DISPENSALUD_FIREBASE_EMULATORS:'1',DJANGO_DATA_DIR:resolve(web,'build/photos-android-state')}});
  let ready=false;for(let i=0;i<100;i++){try{if((await fetch(base+'/salud/')).ok){ready=true;break;}}catch{}await new Promise(r=>setTimeout(r,100));}assert(ready);
  instrumentation=spawn(adb,['-s',device,'shell','am','instrument','-w','-e','class','com.dante.dispensalud.PrivatePhotoCrossClientTest#actualAndroidAndWebShareBothPhotoSubjects',pkg+'.test/androidx.test.runner.AndroidJUnitRunner'],{windowsHide:true});
  instrumentation.stdout.on('data',chunk=>logs+=chunk);instrumentation.stderr.on('data',chunk=>logs+=chunk);
  let finished=false;const done=new Promise(r=>instrumentation.on('exit',code=>{finished=true;r(code);}));
  let state;
  for(let i=0;i<360&&!finished;i++){const result=command(['shell','run-as',pkg,'cat','cache/photos-cross-state.json'],false);try{const candidate=JSON.parse(result.stdout);if(candidate.phase==='android-uploaded'){state=candidate;break;}}catch{}await new Promise(r=>setTimeout(r,250));}
  assert(state,'Android did not publish fixture: '+logs);
  const red=resolve(output,'photo-web-fiction.png');const generated=spawnSync(resolve(web,'.venv/Scripts/python.exe'),['-c',"from PIL import Image; import sys; Image.new('RGB',(120,90),(240,40,25)).save(sys.argv[1])",red],{windowsHide:true});assert.equal(generated.status,0);
  browser=await chromium.launch({headless:true,executablePath:process.env.DISPENSALUD_BROWSER??'C:/Program Files/BraveSoftware/Brave-Browser/Application/brave.exe'});
  const page=await browser.newPage({viewport:{width:1440,height:1000}});
  await page.goto(base+'/ingresar/');await page.getByLabel('Correo electrónico',{exact:true}).fill(state.email);await page.getByLabel('Contraseña',{exact:true}).fill('Fictitious-photos-2026');await page.getByRole('button',{name:'Entrar a mi espacio →',exact:true}).click();await expect(page.locator('.page-heading h1')).toHaveText('Cuidar empieza aquí.');
  await page.goto(base+'/pacientes/');const avatar=page.locator(`[data-photo-subject="patient:${state.patientId}"] img`);
  await expect(avatar).toBeVisible();await expect.poll(()=>avatar.evaluate(image=>image.naturalWidth)).toBeGreaterThan(0);
  assert(await avatar.evaluate(image=>{const canvas=document.createElement('canvas');canvas.width=canvas.height=20;const context=canvas.getContext('2d');context.drawImage(image,0,0);const pixel=context.getImageData(10,10,1,1).data;return pixel[2]>pixel[0];}));
  await page.screenshot({path:resolve(output,'android-photo-visible-web.png'),fullPage:true});
  await page.getByRole('button',{name:'Foto',exact:true}).click();await page.locator('.private-photo-editor input').setInputFiles(red);await page.getByRole('button',{name:'Subir foto',exact:true}).click();await expect(page.locator('.photo-status')).toHaveText('Foto subida y confirmada.');await page.getByRole('button',{name:'Cancelar',exact:true}).click();
  // Use the browser's same authenticated session through the normal profile page.
  await page.goto(base+'/perfil/');await expect(page.locator('[data-photo-subject="profile"] img')).toBeVisible();await page.getByRole('button',{name:'Cambiar foto de perfil',exact:true}).click();await page.locator('.private-photo-editor input').setInputFiles(red);await page.getByRole('button',{name:'Subir foto',exact:true}).click();await expect(page.locator('.photo-status')).toHaveText('Foto subida y confirmada.');await page.getByRole('button',{name:'Cancelar',exact:true}).click();
  // The browser sessionStorage contains SDK state, so use an independent demo client
  // to obtain metadata by header; no token is written to disk or URLs.
  const {initializeApp,deleteApp}=require('firebase/app');const {getAuth,connectAuthEmulator,signInWithEmailAndPassword}=require('firebase/auth');
  const fixtureApp=initializeApp({projectId:'demo-dispensalud-web',apiKey:'demo-key'},'photo-handshake-'+crypto.randomUUID());const auth=getAuth(fixtureApp);connectAuthEmulator(auth,'http://127.0.0.1:9098',{disableWarnings:true});const {user}=await signInWithEmailAndPassword(auth,state.email,'Fictitious-photos-2026');const token=await user.getIdToken(true);
  const metadata=async path=>(await fetch(base+'/api/photos/v1/'+path,{headers:{Authorization:'Bearer '+token}})).json();
  const photo=await metadata('patients/'+state.patientId+'/'),profile=await metadata('profile/');
  assert.notEqual(photo.photoId,state.photoId);assert.notEqual(profile.photoId,state.profileId);
  const ack=resolve(output,'ack.json');await writeFile(ack,JSON.stringify({photoId:photo.photoId,profileId:profile.photoId}));command(['push',ack,'/data/local/tmp/photos-cross-ack.json']);command(['shell','run-as',pkg,'cp','/data/local/tmp/photos-cross-ack.json','cache/photos-cross-ack.json']);
  const code=await done;await writeFile(resolve(output,'instrumentation.log'),logs);assert.equal(code,0,logs);assert(logs.includes('OK (1 test)'),logs);
  command(['shell','am','force-stop',pkg]);
  command(['install','-r',resolve(android,'app/build/outputs/apk/debug/app-debug.apk')]);
  const afterUpdate=command(['shell','am','instrument','-w','-e','class','com.dante.dispensalud.PrivatePhotoCrossClientTest#afterPackageUpdateRetainsPhotoAndLegacy',pkg+'.test/androidx.test.runner.AndroidJUnitRunner']);
  assert(afterUpdate.stdout.includes('OK (1 test)'),afterUpdate.stdout);
  await writeFile(resolve(output,'after-update.log'),afterUpdate.stdout);
  const completed=JSON.parse(command(['shell','run-as',pkg,'cat','cache/photos-cross-state.json']).stdout);assert.equal(completed.phase,'complete');assert(completed.applicationRestartAndUpdatePreservedPhoto);
  await page.goto(base+'/pacientes/');await expect(page.locator(`[data-photo-subject="patient:${state.patientId}"]`)).toBeVisible();await expect(page.locator(`[data-photo-subject="patient:${state.patientId}"] img`)).toHaveCount(0);
  const report={...completed,realAndroidEmulator:true,realBrowser:true,localFirebaseEmulatorsOnly:true,apkInstallPreservedPrivateFixture:true,realAwsOrProductionFirebase:false};await writeFile(resolve(output,'results.json'),JSON.stringify(report,null,2));console.log(JSON.stringify(report));
  await deleteApp(fixtureApp);
}finally{
  await browser?.close();
  if(instrumentation&&!instrumentation.killed)instrumentation.kill();
  if(server?.pid)await new Promise(r=>spawn('taskkill.exe',['/PID',String(server.pid),'/T','/F'],{windowsHide:true,stdio:'ignore'}).on('exit',r));
  for(const port of [8004,9098,8089])command(['reverse','--remove','tcp:'+port],false);
}
