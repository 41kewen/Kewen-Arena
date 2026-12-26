#!/usr/bin/env python3
"""Offline installer for the verified 1.2.0 server / 1.3.1 clients. Python 3.9+, no server control."""
from pathlib import Path
from datetime import datetime, timezone
import argparse, contextlib, hashlib, json, os, re, shutil, sys, tempfile, zipfile

BASE=Path(__file__).resolve().parent
SERVER='kewen-ffa-server.jar'
CLIENT='kewen-armory-client-2.0.0.jar'
ORIGINAL='645f310bb72d08450bbbe2fa99bf8264a74fc642ec16852893a8a53c5534496e'
PROTOCOL='d1329c4bdbbb915f7472f3393229bd78fe2be2c53f5767485a84c092ff1d79c6'
PATCHED='bed4d251efa81742ab862ee74bce279aa27750fc188da00a8b707d746f032aad'
TACZ='fc5f1dab09afd5399604db0f60845d41d46cf015c158cbc12e7ef716cf6bdb46'
ID=re.compile(r'arena-2\.0\.0-\d{8}T\d{12}Z-(server|client)')
def check(condition,message):
    if not condition: raise ValueError(message)
def sha(p):
    h=hashlib.sha256()
    with p.open('rb') as f:
        for chunk in iter(lambda:f.read(1024*1024),b''): h.update(chunk)
    return h.hexdigest()
def child(root,*parts):
    p=root.joinpath(*parts)
    check(p.resolve().is_relative_to(root) and not p.is_symlink() and p.resolve()==p,
          'Refusing path outside the selected tree or a symlink: '+str(p))
    return p
def hashes(folder):
    return {p.name:sha(p) for p in sorted(folder.glob('*.jar'))}
def report_autostart(path):
    # Keep the existing FFA setting. A missing field has the old core's default of true.
    try:
        cfg=json.loads(path.read_text('utf-8-sig'))
        check(isinstance(cfg,dict),'Expected a configuration object in config/kewen-ffa.json')
        mode=cfg.get('autoStartEnabled',True)
        check(isinstance(mode,bool),'autoStartEnabled must be true or false')
    except (json.JSONDecodeError,UnicodeError):
        raise ValueError('Cannot read config/kewen-ffa.json as UTF-8 JSON; check the file before upgrading')
    if mode:
        why='missing, defaults to true' if 'autoStartEnabled' not in cfg else 'true'
        print('NOTICE: autoStartEnabled='+why+'. For manual starts set it to false before starting the server. Config is not edited.')
    else:
        print('INFO: autoStartEnabled=false; manual starts. Config is not edited.')
def read_mod_ids(p):
    with zipfile.ZipFile(p) as jar:
        if 'META-INF/mods.toml' not in jar.namelist():return set()
        doc=jar.read('META-INF/mods.toml').decode('utf-8-sig','replace')
    if sys.version_info>=(3,11):
        import tomllib
        try:
            return {mod['modId'] for mod in tomllib.loads(doc).get('mods',())}
        except (ValueError,KeyError,TypeError):
            pass  # Some older Forge metadata is accepted by NightConfig but not strict TOML.
    ids=set()
    for section in re.split(r'(?m)^[ \t]*\[\[[ \t]*mods[ \t]*\]\][ \t]*(?:#[^\n]*)?\r?$',doc)[1:]:
        block=re.split(r'(?m)^\s*\[',section,1)[0]
        ids.update(re.findall(r"""(?m)^\s*modId\s*=\s*["']([^"']+)["']""",block))
    return ids
def verified_copy(src,dst,digest):
    check(not dst.exists(),'Backup file exists: '+dst.name)
    shutil.copy2(src,dst)
    check(sha(dst)==digest,'Backup verification failed: '+dst.name)
def swap(src,dst,digest,prior=None):
    fd,name=tempfile.mkstemp(dir=dst.parent,prefix='.arena-',suffix='.tmp')
    os.close(fd); tmp=Path(name)
    try:
        shutil.copyfile(src,tmp)
        os.chmod(tmp,0o644)
        check(sha(tmp)==digest,'Staged file verification failed')
        check((not dst.exists()) if prior is None else (dst.is_file() and sha(dst)==prior),
              'Target changed; refusing to overwrite')
        os.replace(tmp,dst)
        check(sha(dst)==digest,'Post-install verification failed')
    finally:
        if tmp.exists():tmp.unlink()

@contextlib.contextmanager
def stopped(root,is_server):
    # This is an additional guard, not a substitute for stopping the process.
    if not is_server:
        yield;return
    props=child(root,'server.properties')
    check(props.is_file(),'No server.properties in this instance')
    settings=dict(line.split('=',1) for line in props.read_text('utf8',errors='replace').splitlines()
                  if line and not line.startswith('#') and '=' in line)
    world=settings.get('level-name','world')
    check(world and '/' not in world and '\\' not in world and world not in ('.','..'),'Nonstandard world path; use a manual install')
    lock=child(root,world,'session.lock')
    if not lock.exists():
        yield;return
    with lock.open('r+b') as f:
        try:
            if os.name=='nt':
                import msvcrt
                msvcrt.locking(f.fileno(),msvcrt.LK_NBLCK,1)
            else:
                import fcntl
                fcntl.lockf(f.fileno(),fcntl.LOCK_EX|fcntl.LOCK_NB)
        except OSError as e:
            raise ValueError('World session is locked. Stop the server first.') from e
        yield

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('action',choices=['check','install','verify','restore'])
    parser.add_argument('side',choices=['server','client'])
    parser.add_argument('--root',required=True,type=Path,help='Dedicated instance root or individual client game directory')
    parser.add_argument('--stopped',action='store_true',help='I verified the dedicated server/client is fully stopped')
    parser.add_argument('--backup',help='Backup ID printed by install, for restore only')
    args=parser.parse_args()
    check(args.action in ('check','verify') or args.stopped,'Stop the server/client, then explicitly pass --stopped')
    check(args.action=='restore' or not args.backup,'--backup is only valid with restore')
    root=args.root.resolve(strict=True)
    check(root.is_dir() and root.parent!=root,'Select an individual instance, not a drive root')
    is_server=args.side=='server'
    name=SERVER if is_server else CLIENT
    folder=child(root,'mods');dest=child(root,'mods',name)
    check(folder.is_dir(),'No mods directory')
    source=BASE/args.side/name
    meta=json.loads((BASE/'artifacts.json').read_text('utf8'))
    digest=meta[args.side]['sha256']
    check(meta[args.side]['file']==name and re.fullmatch('[0-9a-f]{64}',digest),'Wrong release manifest')
    modid='ffaserver' if is_server else 'kewen_armory'
    backup_root=child(root,'kewen-ffa-backups')
    with stopped(root,is_server):
        if args.action=='restore':
            check(args.backup and ID.fullmatch(args.backup) and args.backup.endswith('-'+args.side),'Use --backup <backup-id> from this instance')
            backup=child(root,'kewen-ffa-backups',args.backup)
            info=json.loads(child(backup,'receipt.json').read_text('utf8'))
            check(info['side']==args.side and info['file']==name and info['after']==digest,'Unexpected receipt')
            check(dest.is_file() and sha(dest)==digest,'Current file changed; refusing rollback over a newer release')
            held=child(backup,'removed-'+name)
            if is_server:
                original=child(backup,SERVER)
                check(sha(original)==ORIGINAL and info['before']==ORIGINAL,'Wrong original server backup')
                verified_copy(dest,held,digest)
                swap(original,dest,ORIGINAL,digest)
            else:
                check(info['before'] is None and not held.exists(),'Client installation is not reversible')
                os.replace(dest,held)
                check(sha(held)==digest and not dest.exists(),'Client rollback verification failed')
            print('RESTORE_OK',args.side,'configs, gun packs, world and original client left untouched')
            return
        check(source.is_file() and sha(source)==digest and read_mod_ids(source)=={modid},'Release JAR does not match manifest')
        with zipfile.ZipFile(source) as jar:check(jar.testzip() is None,'Release ZIP CRC failed')
        active=[child(root,'mods',p.name) for p in folder.iterdir() if p.suffix.lower()=='.jar']
        ids={p:read_mod_ids(p) for p in active}
        same=[p for p in active if modid in ids[p]]
        peer=child(root,'mods','ffaclient-1.3.1.jar')
        check(peer.is_file() and sha(peer) in ({PROTOCOL} if is_server else {PROTOCOL,PATCHED}),'Expected FFA Client 1.3.1 not found or modified')
        check([p for p in active if 'ffaclient' in ids[p]]==[peer],'Missing or duplicate FFA Client JAR')
        gun=child(root,'mods','tacz-1.20.1-1.1.7-hotfix2.jar')
        check(gun.is_file() and sha(gun)==TACZ,'Expected TaCZ 1.1.7-hotfix2 not found or modified')
        check([p for p in active if 'tacz' in ids[p]]==[gun],'Missing or duplicate TaCZ JAR')
        check(not any(('kewen_armory' if is_server else 'ffaserver') in ids[p] for p in active),'Wrong-side mod in this directory')
        if is_server:
            cfg=child(root,'config','kewen-ffa.json')
            check(cfg.is_file(),'Missing config/kewen-ffa.json')
            report_autostart(cfg)
        if args.action=='verify':
            check(same==[dest] and sha(dest)==digest,'Installed version, file name or mod ID does not match this release')
            print('VERIFY_OK',args.side,'target=',dest,'sha256=',digest)
            return
        if is_server:
            check(same==[dest] and sha(dest)==ORIGINAL,'Expected exactly the verified kewen-ffa-server.jar 1.2.0; refusing replacement')
        else:check(not same and not dest.exists(),'Client add-on already present; do not install twice')
        print('CHECK_OK',args.side,'target=',dest,'new_sha256=',digest)
        if args.action=='check':return
        bid='arena-2.0.0-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%S%fZ')+'-'+args.side
        backup=child(root,'kewen-ffa-backups',bid)
        backup.mkdir(parents=True,exist_ok=False)
        before=ORIGINAL if is_server else None
        info={'side':args.side,'file':name,'before':before,'after':digest,'modsBefore':hashes(folder)}
        if is_server:
            verified_copy(dest,backup/SERVER,ORIGINAL)
            for cfg in ('kewen-ffa.json','kewen-arenas.json'):
                c=child(root,'config',cfg)
                if c.is_file():verified_copy(c,backup/cfg,sha(c))
        (backup/'receipt.json').write_text(json.dumps(info,indent=2,ensure_ascii=False)+'\n','utf8')
        print('BACKUP_ID='+bid,flush=True)
        swap(source,dest,digest,before)
        print('INSTALL_OK',args.side,digest)
if __name__=='__main__':
    try:main()
    except (OSError,ValueError,KeyError,zipfile.BadZipFile) as error:
        print('STOP:',error,file=sys.stderr);sys.exit(2)
