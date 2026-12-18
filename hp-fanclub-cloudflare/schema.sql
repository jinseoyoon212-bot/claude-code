CREATE TABLE IF NOT EXISTS meetings(
  id TEXT PRIMARY KEY, title TEXT NOT NULL, day TEXT NOT NULL, hhmm TEXT NOT NULL,
  place TEXT NOT NULL DEFAULT '', details TEXT NOT NULL DEFAULT '', color TEXT NOT NULL DEFAULT 'Yellow');
CREATE TABLE IF NOT EXISTS kv(k TEXT PRIMARY KEY, v TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS cast_roles(char_id TEXT PRIMARY KEY, member TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS accounts(char_id TEXT PRIMARY KEY, member TEXT NOT NULL, salt TEXT NOT NULL, hash TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS members(id TEXT PRIMARY KEY, name TEXT NOT NULL, score INTEGER NOT NULL, ts INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS chat(
  id INTEGER PRIMARY KEY AUTOINCREMENT, char_id TEXT NOT NULL, name TEXT NOT NULL, real_name TEXT NOT NULL,
  house TEXT NOT NULL, body TEXT NOT NULL, ts INTEGER NOT NULL,
  file_id TEXT, reply_to INTEGER, nonce TEXT, deleted INTEGER NOT NULL DEFAULT 0, upd INTEGER NOT NULL DEFAULT 0, to_char TEXT);
CREATE TABLE IF NOT EXISTS files(id TEXT PRIMARY KEY, char_id TEXT NOT NULL, name TEXT NOT NULL, mime TEXT NOT NULL, size INTEGER NOT NULL, w INTEGER NOT NULL DEFAULT 0, h INTEGER NOT NULL DEFAULT 0, data TEXT NOT NULL, ts INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS reactions(msg_id INTEGER NOT NULL, char_id TEXT NOT NULL, emoji TEXT NOT NULL, PRIMARY KEY(msg_id,char_id,emoji));
CREATE TABLE IF NOT EXISTS sessions(th TEXT PRIMARY KEY, kind TEXT NOT NULL, char_id TEXT, member TEXT, exp INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS throttle(k TEXT PRIMARY KEY, n INTEGER NOT NULL, ts INTEGER NOT NULL);

INSERT OR IGNORE INTO meetings VALUES('m1','Yule Ball night','2026-12-19','19:00','Great Hall Café, 2F','Costume party + Butterbeer. Dress robes encouraged.','Yellow');
INSERT OR IGNORE INTO meetings VALUES('m2','Book club','2027-01-09','15:00','City library room B','Philosopher''s Stone, chapters 1–6.','Mint');
INSERT OR IGNORE INTO meetings VALUES('m3','Movie night','2027-01-23','18:30','Room of Requirement (host TBA)','Chamber of Secrets, extended cut.','Blue');
INSERT OR IGNORE INTO meetings VALUES('m4','House Cup trivia','2027-02-06','14:00','Great Hall Café, 2F','Team quiz by house. Points to the winners!','Pink');
INSERT OR IGNORE INTO meetings VALUES('m5','Wand-making workshop','2027-02-20','14:00','Ollivanders corner, maker space','Craft your own wand from wood and resin.','Lilac');
INSERT OR IGNORE INTO kv VALUES('rules','["New members take the HPFT — 13 of 15 to join.","Spoilers for the new series go in a spoiler thread.","House pride yes, house wars no.","Bring snacks (Chocolate Frogs count)."]');
CREATE TABLE IF NOT EXISTS push_subs(endpoint TEXT PRIMARY KEY, char_id TEXT, ts INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS pushq(id INTEGER PRIMARY KEY AUTOINCREMENT, endpoint TEXT NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL, tag TEXT NOT NULL, tab TEXT NOT NULL, ts INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS calls(id TEXT PRIMARY KEY, caller TEXT NOT NULL, callee TEXT NOT NULL, kind TEXT NOT NULL, state TEXT NOT NULL, offer TEXT NOT NULL, answer TEXT, created INTEGER NOT NULL, ts INTEGER NOT NULL);
