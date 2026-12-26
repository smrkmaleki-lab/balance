// Bound to your own Google Sheet (Extensions -> Apps Script).
// Enable the advanced Sheets service. Configure SPREADSHEET_ID and SYNC_TOKEN in Script Properties.
const MONTHS = ["فروردین","اردیبهشت","خرداد","تیر","مرداد","شهریور","مهر","آبان","آذر","دی","بهمن","اسفند"];
const TAB = "جزئیات هزینه ها";
const PREFIX = "balance-sync:v1:";
const SHARED = "balance-sync:v2:";
const CLAIM = "balance-sync:device:";
const ID_RE = /^[A-Za-z0-9_-]{43}$/;
function validId_(id) { return typeof id==="string" && ID_RE.test(id); }
function parseNote_(note,row) {
  const lines=note.split("\n");
  if(!lines[0].startsWith(PREFIX) || !validId_(lines[0].slice(PREFIX.length))) return null;
  const entry={row,note,ids:new Set([lines[0].slice(PREFIX.length)]),devices:new Set(),fingerprint:null,dirty:false};
  for(const line of lines.slice(1)) {
    if(line.startsWith(SHARED) && validId_(line.slice(SHARED.length))) entry.fingerprint=line.slice(SHARED.length);
    else if(line.startsWith(CLAIM)) {
      const pair=line.slice(CLAIM.length).split(":");
      if(pair.length===2 && pair.every(validId_)) { entry.devices.add(pair[0]); entry.ids.add(pair[1]); }
    }
  }
  return entry;
}
function claim_(entry,r) {
  if(!entry.fingerprint) { entry.fingerprint=r.fingerprint; entry.note+="\n"+SHARED+r.fingerprint; }
  entry.note+="\n"+CLAIM+r.device+":"+r.id;
  entry.devices.add(r.device); entry.ids.add(r.id); entry.dirty=true;
}
const HEADERS = ["تاریخ","ماه","مقدار","دسته بندی","زیر دسته بندی","توضیحات"];
const EXTRA_HEADERS=["تاریخ کامل شمسی","ساعت تراکنش","مقصد تراکنش"];

function reply_(data) {
  return ContentService.createTextOutput(JSON.stringify(data)).setMimeType(ContentService.MimeType.JSON);
}
function equal_(a,b) {
  if(typeof a !== "string" || typeof b !== "string" || a.length !== b.length) return false;
  let d=0; for(let i=0;i<a.length;i++) d |= a.charCodeAt(i)^b.charCodeAt(i);
  return d===0;
}
function valid_(r, test) {
  return r && validId_(r.id) &&
    ((r.fingerprint===undefined && r.device===undefined) ||
     (!test && validId_(r.fingerprint) && validId_(r.device))) &&
    Number.isInteger(r.day) && r.day>=1 && r.day<=31 && MONTHS.includes(r.month) &&
    typeof r.amount==="number" && Number.isFinite(r.amount) && (test ? r.amount===0 : r.amount>0) &&
    r.amount<=Number.MAX_SAFE_INTEGER &&
    (r.fullDate===undefined || (typeof r.fullDate==="string" && /^\d{4}\/(0[1-9]|1[0-2])\/(0[1-9]|[12]\d|3[01])$/.test(r.fullDate) &&
        Number(r.fullDate.slice(5,7))===MONTHS.indexOf(r.month)+1 && Number(r.fullDate.slice(8))===r.day)) &&
    (r.time===undefined || (typeof r.time==="string" && /^(?:[01]\d|2[0-3]):[0-5]\d(?::[0-5]\d)?(?: \((?:دریافت پیامک|زمان ثبت‌شده)\))?$/.test(r.time))) &&
    (r.destination===undefined || (!test && typeof r.destination==="string" && r.destination.length>0 && r.destination.length<=120 && !/[\u0000-\u001f\u007f]/.test(r.destination)));
}
function doPost(e) {
  let lock;
  try {
    const props = PropertiesService.getScriptProperties();
    const token = props.getProperty("SYNC_TOKEN");
    const id = props.getProperty("SPREADSHEET_ID");
    if(!token || token.length<32 || !id || !e || !e.postData || e.postData.contents.length>65536)
      return reply_({ok:false});
    const body=JSON.parse(e.postData.contents);
    const test=body.mode==="test";
    if(!equal_(body.token,token) || !Array.isArray(body.rows) ||
       (body.mode!==undefined && !test) || (test && body.rows.length!==1) ||
       body.rows.length>50 || !body.rows.every(r=>valid_(r,test))) return reply_({ok:false});
    lock=LockService.getScriptLock();
    if(!lock.tryLock(25000)) return reply_({ok:false});
    const sheet=SpreadsheetApp.openById(id).getSheetByName(TAB);
    if(!sheet || !sheet.getRange(1,1,1,6).getValues()[0].every((v,i)=>v===HEADERS[i]))
      return reply_({ok:false});
    const hasExtra=sheet.getMaxColumns()>=9 && sheet.getRange(1,7,1,3).getValues()[0].every((v,i)=>v===EXTRA_HEADERS[i]);
    if(!hasExtra && body.rows.some(r=>r.fullDate!==undefined || r.time!==undefined || r.destination!==undefined))return reply_({ok:false});
    const width=hasExtra?9:6;
    // Scan existing content and notes only in the relevant columns, never change existing rows.
    const n=Math.max(sheet.getLastRow(),1);
    const notes=n>1?sheet.getRange(2,1,n-1,width).getNotes():[];
    const values=n>1?sheet.getRange(2,1,n-1,width).getValues():[];
    const formulas=n>1?sheet.getRange(2,1,n-1,width).getFormulas():[];
    const seen=new Map();
    const shared=new Map();
    const existing=[];
    function index_(entry) {
      if(!entry.fingerprint)return;
      if(!shared.has(entry.fingerprint))shared.set(entry.fingerprint,[]);
      if(!shared.get(entry.fingerprint).includes(entry))shared.get(entry.fingerprint).push(entry);
    }
    const occupied=new Set();
    for(let i=0;i<values.length;i++) {
      const note=notes[i][2];
      const entry=parseNote_(note,i+2);
      if(entry) {
        existing.push(entry);
        for(const local of entry.ids)seen.set(local,entry);
        index_(entry);
      }
      if(notes[i].some(Boolean) || values[i].some(v=>v!=="" && v!==null) || formulas[i].some(Boolean)) occupied.add(i+2);
    }
    const rows=[];
    for(const r of body.rows) {
      const prior=seen.get(r.id);
      if(prior) {
        // A pre-upgrade request might have committed without the acknowledgment.
        if(r.fingerprint && !prior.fingerprint && !prior.devices.size) {
          claim_(prior,r); index_(prior);
        }
        continue;
      }
      // A shared fingerprint is only a cross-device match. Same-device distinct IDs always
      // retain separate rows. If several rows are plausible, prefer retaining the expense.
      const candidates=r.fingerprint?(shared.get(r.fingerprint)||[]).filter(e=>!e.devices.has(r.device)):[];
      if(candidates.length===1) {
        const match=candidates[0];
        claim_(match,r); seen.set(r.id,match);
        continue;
      }
      const entry=parseNote_(PREFIX+r.id,0);
      if(r.fingerprint)claim_(entry,r);
      seen.set(r.id,entry); index_(entry);
      rows.push({...r,entry});
    }
    const requests=[];
    // Only the private sync note changes on an existing row. Never overwrite user values.
    for(const entry of existing) if(entry.dirty) requests.push({updateCells:{
      start:{sheetId:sheet.getSheetId(),rowIndex:entry.row-1,columnIndex:2},
      rows:[{values:[{note:entry.note}]}],fields:"note"}});
    if(rows.length) {
      // Fill the first genuinely empty data rows, ignoring distant template/formula rows.
      // Never overwrite a formula, cell note or a manually entered value.
      const targets=[];
      let candidate=2;
      for(const row of rows) {
        while(occupied.has(candidate)) candidate++;
        targets.push(candidate++);
      }
      const needed=targets[targets.length-1];
      if(needed>sheet.getMaxRows()) {
        requests.push({appendDimension:{sheetId:sheet.getSheetId(),dimension:"ROWS",length:needed-sheet.getMaxRows()}});
        // Extend just the category validation and formatting from the previous prepared row.
        requests.push({copyPaste:{source:{sheetId:sheet.getSheetId(),startRowIndex:sheet.getMaxRows()-1,endRowIndex:sheet.getMaxRows(),startColumnIndex:0,endColumnIndex:width},destination:{sheetId:sheet.getSheetId(),startRowIndex:sheet.getMaxRows(),endRowIndex:needed,startColumnIndex:0,endColumnIndex:width},pasteType:"PASTE_FORMAT"}});
        requests.push({copyPaste:{source:{sheetId:sheet.getSheetId(),startRowIndex:sheet.getMaxRows()-1,endRowIndex:sheet.getMaxRows(),startColumnIndex:3,endColumnIndex:5},destination:{sheetId:sheet.getSheetId(),startRowIndex:sheet.getMaxRows(),endRowIndex:needed,startColumnIndex:3,endColumnIndex:5},pasteType:"PASTE_DATA_VALIDATION"}});
      }
      // Group contiguous targets. Keep D-F manual except the explicit test description.
      for(let start=0;start<rows.length;) {
        let end=start+1;
        while(end<rows.length && targets[end]===targets[end-1]+1) end++;
        requests.push({updateCells:{start:{sheetId:sheet.getSheetId(),rowIndex:targets[start]-1,columnIndex:0},
          rows:rows.slice(start,end).map(r=>({values:[{userEnteredValue:{numberValue:r.day}},
            {userEnteredValue:{stringValue:r.month}},{userEnteredValue:{numberValue:r.amount},note:r.entry.note}]})),
          fields:"userEnteredValue,note"}});
        if(hasExtra) requests.push({updateCells:{start:{sheetId:sheet.getSheetId(),rowIndex:targets[start]-1,columnIndex:6},
          rows:rows.slice(start,end).map(r=>({values:[r.fullDate,r.time,r.destination].map(v=>v===undefined?{}:{userEnteredValue:{stringValue:v}})})),
          fields:"userEnteredValue"}});
        start=end;
      }
      if(test) requests.push({updateCells:{start:{sheetId:sheet.getSheetId(),rowIndex:targets[0]-1,columnIndex:5},
        rows:[{values:[{userEnteredValue:{stringValue:"این مقدار برای تست اتصال Balance Sheets است"}}]}],
        fields:"userEnteredValue"}});
    }
    if(requests.length) Sheets.Spreadsheets.batchUpdate({requests},id);
    return reply_({ok:true,ids:body.rows.map(r=>r.id)});
  } catch(err) {
    // Deliberately do not log request content, tokens or financial values.
    return reply_({ok:false});
  } finally { if(lock && lock.hasLock()) lock.releaseLock(); }
}
