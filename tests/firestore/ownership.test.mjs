import { after, before, beforeEach, test } from 'node:test';
import { readFile } from 'node:fs/promises';
import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { doc, collection, getDoc, getDocs, setDoc, deleteDoc, serverTimestamp } from 'firebase/firestore';
import { createHash } from 'node:crypto';

let env;
before(async () => {
  if (!process.env.FIRESTORE_EMULATOR_HOST) throw new Error('Se requiere Emulator Suite; nunca ejecutar contra producción');
  env = await initializeTestEnvironment({ projectId: 'demo-dispensalud-sync', firestore: { rules: await readFile('firestore.rules', 'utf8') } });
});
beforeEach(async () => env.clearFirestore());
after(async () => { if (env) await env.cleanup(); });
const db = (uid = 'A', verified = true) => uid ? env.authenticatedContext(uid, { email_verified: verified }).firestore() : env.unauthenticatedContext().firestore();
const ref = (database, kind = 'patients', id = 'p1', uid = 'A') => doc(database, 'users', uid, kind, id);
const patient = { nombre: 'Paciente local', edad: 70, foto: null, notas: '', contactoEmergencia: 'Contacto' };
const treatment = { patientId: 'p1', medicamento: 'Prueba', dosis: 'Dosis de prueba', horarios: ['08:00', '20:00'], compartimento: 1, fechaInicio: 20000, fechaFin: null, activo: true };
const dose = { patientId: 'p1', treatmentId: 't1', fechaHoraProgramada: 1760000000000, fechaHoraReal: null, estado: 'PENDING' };
const alert = { patientId: 'p1', tipo: 'STOCK_BAJO', mensaje: 'Alerta local', fecha: 1760000000000, leida: false };
const record = (id, body, extra = {}) => ({ ownerUid: 'A', id, schemaVersion: 1, revision: 1, mutationId: 'mutation-1', deleted: false, updatedAt: serverTimestamp(), body, ...extra });
async function seed() {
  const a = db();
  await setDoc(ref(a), record('p1', patient));
  await setDoc(ref(a, 'treatments', 't1'), record('t1', treatment));
  await setDoc(ref(a, 'doseEvents', 'd1'), record('d1', dose));
  await setDoc(ref(a, 'alerts', 'a1'), record('a1', alert));
  await setDoc(ref(a, 'preferences', 'presentation'), record('presentation', { profile: 'Usuario' }));
  return a;
}

test('A puede crear, consultar y listar sus cinco colecciones; B tiene espacio independiente', async () => {
  const a = await seed();
  for (const kind of ['patients', 'treatments', 'doseEvents', 'alerts', 'preferences']) await assertSucceeds(getDocs(collection(a, 'users', 'A', kind)));
  await assertSucceeds(setDoc(ref(db('B'), 'patients', 'p1', 'B'), record('p1', patient, { ownerUid: 'B' })));
});
for (const identity of ['B', null]) test(`${identity ?? 'anónimo'} no lee, lista, crea, cambia ni borra datos de A`, async () => {
  await seed(); const other = db(identity);
  for (const [kind, id] of [['patients','p1'], ['treatments','t1'], ['doseEvents','d1'], ['alerts','a1'], ['preferences','presentation']]) {
    await assertFails(getDoc(ref(other,kind,id)));
    await assertFails(getDocs(collection(other,'users','A',kind)));
    await assertFails(setDoc(ref(other,kind,id), record(id, kind === 'patients' ? patient : {})));
    await assertFails(deleteDoc(ref(other,kind,id)));
  }
});
test('correo no verificado y rutas no previstas se deniegan', async () => {
  await assertFails(setDoc(ref(db('A',false)),record('p1',patient)));
  await assertFails(getDoc(ref(db('A',false))));
  await assertFails(setDoc(doc(db(),'patients','p1'),record('p1',patient)));
  await assertFails(setDoc(ref(db(),'devices','x'),record('x',{})));
});
test('propietario, campos extras, esquema, tipos, rangos, fotos locales y demo se validan', async () => {
  const a = db();
  for (const extra of [{ ownerUid:'B' },{ id:'otro' },{ schemaVersion:2 },{ revision:2 },{ permisos:['admin'] },{ updatedAt:'ayer' },{ deleted:'false' }])
    await assertFails(setDoc(ref(a),record('p1',patient,extra)));
  for (const change of [{ edad:'70' },{ edad:131 },{ edad:1.5 },{ foto:'content://foto-local' },{ nombre:'' },{ nombre:'   ' },{ extra:true }])
    await assertFails(setDoc(ref(a),record('p1',{...patient,...change})));
  await assertFails(setDoc(ref(a,'patients','demo-p1'),record('demo-p1',patient)));
});
test('tratamiento valida horarios, fechas y padre de la misma cuenta', async () => {
  const a = db(); await setDoc(ref(a),record('p1',patient));
  for (const change of [{ patientId:'missing' },{ horarios:[] },{ horarios:['08:00','08:00'] },{ horarios:[480] },{ horarios:['24:00'] },{ horarios:['08:00,09:00'] },{ horarios:[{x:'08:00'}] },{ compartimento:29 },{ fechaFin:19999 },{ activo:'true' }])
    await assertFails(setDoc(ref(a,'treatments','t1'),record('t1',{...treatment,...change})));
  await assertSucceeds(setDoc(ref(a,'treatments','t1'),record('t1',treatment)));
  await assertSucceeds(setDoc(ref(a,'treatments','t24'),record('t24',{...treatment,horarios:Array.from({length:24},(_,i)=>String(i).padStart(2,'0')+':00')})));
});
test('dosis valida relación, identidad, estado y tiempos; alertas validan tipos', async () => {
  const a = await seed();
  for (const change of [{ treatmentId:'missing' },{ patientId:'missing' },{ estado:'TAKEN',fechaHoraReal:null },{ estado:'LATE',fechaHoraReal:1 },{ estado:'UNKNOWN' },{ fechaHoraProgramada:'hoy' }])
    await assertFails(setDoc(ref(a,'doseEvents','bad'),record('bad',{...dose,...change})));
  await assertFails(setDoc(ref(a,'doseEvents','d1'),record('d1',{...dose,fechaHoraProgramada:1760000000001},{revision:2,mutationId:'mutation-2'})));
  await assertSucceeds(setDoc(ref(a,'doseEvents','d1'),record('d1',{...dose,estado:'TAKEN',fechaHoraReal:1760000000001},{revision:2,mutationId:'mutation-2'})));
  await assertFails(setDoc(ref(a,'alerts','bad'),record('bad',{...alert,leida:'yes'})));
  await assertFails(setDoc(ref(a,'alerts','bad'),record('bad',{...alert,tipo:'UNKNOWN'})));
});
test('revisiones evitan sobrescritura obsoleta; bajas no se borran ni resucitan', async () => {
  const a=await seed();
  await assertFails(setDoc(ref(a),record('p1',patient,{mutationId:'mutation-2'})));
  await assertFails(setDoc(ref(a),record('p1',patient,{revision:2})));
  await assertSucceeds(setDoc(ref(a),record('p1',patient,{revision:2,mutationId:'mutation-2',deleted:true})));
  await assertFails(deleteDoc(ref(a)));
  await assertFails(setDoc(ref(a),record('p1',patient,{revision:3,mutationId:'mutation-3'})));
});
test('desactivar tratamiento conserva eventos; perfil no concede permisos', async () => {
  const a=await seed();
  await assertSucceeds(setDoc(ref(a,'treatments','t1'),record('t1',{...treatment,activo:false,scheduleRevision:1},{revision:2,mutationId:'mutation-2'})));
  await assertSucceeds(getDoc(ref(a,'doseEvents','d1')));
  for (const profile of ['Familiar','Enfermera','Administrador']) await assertFails(setDoc(ref(a,'preferences','presentation'),record('presentation',{profile},{revision:2,mutationId:'mutation-2'})));
  await assertSucceeds(setDoc(ref(a,'preferences','presentation'),record('presentation',{profile:'Cuidador'},{revision:2,mutationId:'mutation-2'})));
  await assertFails(getDoc(ref(a,'patients','p1','B')));
});

const planKey = 'a'.repeat(64);
const generatedId = (at=dose.fechaHoraProgramada,key=planKey) => 'dose-' + createHash('sha256').update(`v1|t1|${at}|${key}`).digest('hex');
const generated = { ...dose, origin:'GENERATED',planKey,recordSource:null,recordedAt:null };
test('dosis generada valida metadatos completos, tipos e identidad determinista', async () => {
  const a=await seed(); const id=generatedId();
  await assertSucceeds(setDoc(ref(a,'doseEvents',id),record(id,generated)));
  await assertFails(setDoc(ref(a,'doseEvents','random'),record('random',generated)));
  for(const change of [{origin:'DEVICE'},{planKey:'123'},{recordedAt:'ahora'},{recordSource:'HARDWARE'},{recordSource:'MANUAL'}])
    await assertFails(setDoc(ref(a,'doseEvents',id),record(id,{...generated,...change},{revision:2,mutationId:'m2'})));
  const partial={...generated};delete partial.recordedAt;
  await assertFails(setDoc(ref(a,'doseEvents',id),record(id,partial,{revision:2,mutationId:'m2'})));
  await assertFails(setDoc(ref(db('B'),'doseEvents',id),record(id,generated)));
  await assertFails(setDoc(ref(db(null),'doseEvents',id),record(id,generated)));
});

test('registro manual no admite toma ni confirmacion futuras ni reinicia un resultado', async () => {
  const a=await seed(); const id=generatedId();
  await setDoc(ref(a,'doseEvents',id),record(id,generated));
  const now=Date.now()-1000;
  const taken={...generated,estado:'LATE',fechaHoraReal:dose.fechaHoraProgramada+60000,recordSource:'MANUAL',recordedAt:now};
  await assertSucceeds(setDoc(ref(a,'doseEvents',id),record(id,taken,{revision:2,mutationId:'m2'})));
  for(const body of [generated,{...taken,recordedAt:Date.now()+600000},{...taken,fechaHoraReal:Date.now()+600000},{...taken,estado:'TAKEN'},{...taken,origin:'LEGACY',planKey:''}])
    await assertFails(setDoc(ref(a,'doseEvents',id),record(id,body,{revision:3,mutationId:'m3'})));
  await assertSucceeds(setDoc(ref(a,'doseEvents','manual-recovered'),record('manual-recovered',{...taken,origin:'MANUAL',planKey:''})));
  const future=Date.now()+600000;const futureId=generatedId(future);
  await assertFails(setDoc(ref(a,'doseEvents',futureId),record(futureId,{...taken,fechaHoraProgramada:future,fechaHoraReal:future+1,recordedAt:future+1})));
});

test('version de agenda crece solo al cambiar fechas, horas o actividad y no retrocede', async () => {
  const a=await seed();
  for(const scheduleRevision of [-1,'1',1.5,1000000000])
    await assertFails(setDoc(ref(a,'treatments','invalid'),record('invalid',{...treatment,scheduleRevision})));
  await assertFails(setDoc(ref(a,'treatments','t1'),record('t1',{...treatment,horarios:['09:00']},{revision:2,mutationId:'m2'})));
  await assertSucceeds(setDoc(ref(a,'treatments','t1'),record('t1',{...treatment,horarios:['09:00'],scheduleRevision:1},{revision:2,mutationId:'m2'})));
  await assertFails(setDoc(ref(a,'treatments','t1'),record('t1',treatment,{revision:3,mutationId:'m3'})));
  await assertSucceeds(setDoc(ref(a,'treatments','t1'),record('t1',{...treatment,scheduleRevision:2},{revision:3,mutationId:'m3'})));
});

test('baja de pendiente conserva la agenda que lo retiró y nunca resucita', async () => {
  const a=await seed();const id=generatedId();
  await setDoc(ref(a,'doseEvents',id),record(id,generated));
  await assertFails(setDoc(ref(a,'doseEvents',id),record(id,{...generated,retiredByPlanKey:planKey},{revision:2,mutationId:'m2'})));
  await assertFails(setDoc(ref(a,'doseEvents',id),record(id,{...generated,retiredByPlanKey:123},{revision:2,mutationId:'m2',deleted:true})));
  await assertSucceeds(setDoc(ref(a,'doseEvents',id),record(id,{...generated,retiredByPlanKey:planKey},{revision:2,mutationId:'m2',deleted:true})));
  await assertFails(setDoc(ref(a,'doseEvents',id),record(id,generated,{revision:3,mutationId:'m3'})));
});
