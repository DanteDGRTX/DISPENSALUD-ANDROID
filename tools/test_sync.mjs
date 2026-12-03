// Keep this CLI version's emulator cache separate from other DispenSalud projects.
import {spawn} from 'node:child_process';
import {mkdir} from 'node:fs/promises';
import {existsSync} from 'node:fs';
import {dirname,resolve} from 'node:path';
import {fileURLToPath} from 'node:url';

const root=resolve(dirname(fileURLToPath(import.meta.url)),'..');
const cache=resolve(root,'build/firebase-emulators');await mkdir(cache,{recursive:true});
const env={...process.env,FIREBASE_EMULATORS_PATH:cache};
const studio='C:/Program Files/Android/Android Studio/jbr';
if(!env.JAVA_HOME&&process.platform==='win32'&&existsSync(studio))env.JAVA_HOME=studio;
if(env.JAVA_HOME)env.PATH=resolve(env.JAVA_HOME,'bin')+(process.platform==='win32'?';':':')+(env.PATH??env.Path??'');
if(process.platform==='win32')delete env.Path;
const command=process.argv.includes('--rules-only')?'node --test tests/firestore/*.test.mjs':
  'powershell -NoProfile -ExecutionPolicy Bypass -File tools/test_firestore.ps1';
const child=spawn(process.execPath,[resolve(root,'node_modules/firebase-tools/lib/bin/firebase.js'),
  'emulators:exec','--config',resolve(root,'firebase.json'),'--project','demo-dispensalud-sync','--only','firestore',command],
  {cwd:root,env,stdio:'inherit',windowsHide:true});
child.once('error',()=>{process.exitCode=1;});
child.once('exit',code=>{process.exitCode=code??1;});
