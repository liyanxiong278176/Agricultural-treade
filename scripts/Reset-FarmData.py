"""Explicit one-time reset. Never called against the business database by regression."""
import argparse, datetime, json, re, subprocess, uuid
from pathlib import Path

p=argparse.ArgumentParser()
p.add_argument('--mysql-bin',required=True);p.add_argument('--database',required=True)
p.add_argument('--mode',choices=['business','scenario'],required=True)
p.add_argument('--confirm',required=True);p.add_argument('--output',required=True)
a=p.parse_args();root=Path(__file__).resolve().parent.parent
if a.confirm!='RESET_OLD_FARM_DATA': raise SystemExit('Explicit reset phrase required')
port=13316 if a.mode=='business' else 13317
if a.mode=='business' and a.database!='harvest': raise SystemExit('Unexpected business database')
if a.mode=='scenario' and not re.fullmatch(r'harvest_scenario_[a-z0-9_]+',a.database): raise SystemExit('Only retained scenario databases may be reset here')
exe=Path(a.mysql_bin)/'mysql.exe'
base=[str(exe),'--no-defaults','--protocol=TCP','-h127.0.0.1',f'-P{port}','-uroot','--default-character-set=utf8mb4','--batch','--skip-column-names']
def sql(text):
    r=subprocess.run(base+[a.database,'-e',text],capture_output=True,encoding='utf-8',errors='strict')
    if r.returncode: raise RuntimeError(r.stderr)
    return r.stdout.strip()
expected=(root/'.local'/('mysql-data' if a.mode=='business' else 'regression/mysql-data')).resolve()
actual=Path(sql('SELECT @@datadir')).resolve()
if actual!=expected: raise SystemExit(f'Unexpected MySQL data directory: {actual}')
out=Path(a.output).resolve();out.mkdir(parents=True,exist_ok=False)
backup=out/'before-reset.sql'
r=subprocess.run([str(Path(a.mysql_bin)/'mysqldump.exe'),'--no-defaults','--protocol=TCP','-h127.0.0.1',f'-P{port}','-uroot','--single-transaction','--default-character-set=utf8mb4',f'--result-file={backup}',a.database],capture_output=True)
if r.returncode: raise SystemExit('Backup failed; reset was not performed')
tables=sql('SHOW TABLES').splitlines()
if any(not re.fullmatch(r'[a-zA-Z0-9_]+',t) for t in tables): raise SystemExit('Invalid table identifier')
before=sql('SELECT COUNT(*) FROM farm_user')
keep={'farm_user','auth_session','farm_state','flyway_schema_history'}
epoch=str(uuid.uuid4())
statement='START TRANSACTION;'+''.join(f'DELETE FROM `{t}`;' for t in tables if t not in keep)+f"UPDATE farm_state SET epoch='{epoch}',enforced=TRUE WHERE id=1;COMMIT;"
sql(statement)
after=sql('SELECT COUNT(*) FROM farm_user')
if before!=after: raise RuntimeError('Account retention check failed')
manifest={'database':a.database,'port':port,'mode':a.mode,'epoch':epoch,'accounts':int(after),'backup':str(backup),'time':datetime.datetime.now(datetime.timezone.utc).isoformat()}
(out/'reset.json').write_text(json.dumps(manifest,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps(manifest,ensure_ascii=False))
