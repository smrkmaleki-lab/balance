
const assert=require("assert");
const vm=require("vm");
let formulaRows=new Set(); let table=[["تاریخ","ماه","مقدار","دسته بندی","زیر دسته بندی","توضیحات","تاریخ کامل شمسی","ساعت تراکنش","مقصد تراکنش"],[1,"دی",100,"manual","", "note"]], notes=["",""], writes=0, locked=false;
const sheet={getSheetId:()=>2,getLastRow:()=>table.length,getMaxRows:()=>1000,getMaxColumns:()=>25,getRange:(r,c,n,m)=>({getValues:()=>table.slice(r-1,r-1+n).map(x=>Array.from({length:m},(_,i)=>x[c-1+i]??"")),getNotes:()=>Array.from({length:n},(_,i)=>Array.from({length:m},(_,j)=>c+j===3?(notes[r+i-1]??""):"")),getFormulas:()=>Array.from({length:n},(_,i)=>Array.from({length:m},(_,j)=>formulaRows.has(r+i)&&c+j===2?"=IF(FALSE,1,\\\"\\\")":""))})};
const ctx={ContentService:{MimeType:{JSON:"json"},createTextOutput:x=>({setMimeType(){return JSON.parse(x)}})},PropertiesService:{getScriptProperties:()=>({getProperty:k=>k==="SYNC_TOKEN"?"a".repeat(64):"test"})},LockService:{getScriptLock:()=>({tryLock:()=>{locked=true;return true},hasLock:()=>locked,releaseLock:()=>{locked=false}})},SpreadsheetApp:{openById:()=>({getSheetByName:n=>n==="جزئیات هزینه ها"?sheet:null})},Sheets:{Spreadsheets:{batchUpdate:(data)=>{writes++;for(let q of data.requests) {let u=q.updateCells;if(!u) continue;for(let i=0;i<u.rows.length;i++){let index=u.start.rowIndex+i;if(!table[index]){table[index]=[];notes[index]="";}for(let j=0;j<u.rows[i].values.length;j++){let v=u.rows[i].values[j];if(u.fields.includes("userEnteredValue"))table[index][u.start.columnIndex+j]=v.userEnteredValue?.numberValue??v.userEnteredValue?.stringValue??"";if(v.note)notes[index]=v.note;}}}}}}};
vm.createContext(ctx);
vm.runInContext(require("fs").readFileSync(require("path").join(__dirname,"Code.gs"),"utf8"),ctx);
const request=(rows,token="a".repeat(64),mode)=>ctx.doPost({postData:{contents:JSON.stringify({rows,token,mode})}});
let row={id:"A".repeat(43),day:5,month:"دی",amount:123.4};
assert.equal(request([row],"wrong").ok,false);
assert.equal(request([{...row,amount:-1}]).ok,false);
assert.equal(request([row]).ok,true);assert.equal(table.length,3);assert.equal(table[1][3],"manual");assert.equal(table[2][2],123.4);assert.equal(request([row]).ok,true);assert.equal(table.length,3);assert.equal(writes,1);
console.log("PASS: auth, validation, append, manual preservation, retry idempotency");

assert.equal(request([]).ok,true);assert.equal(table.length,3);assert.equal(writes,1);
let zero={...row,id:"B".repeat(43),amount:0};
assert.equal(request([zero]).ok,false);
assert.equal(request([row],"a".repeat(64),"test").ok,false);
assert.equal(request([zero],"wrong","test").ok,false);
assert.equal(request([zero],"a".repeat(64),"test").ok,true);
assert.equal(table.length,4);assert.equal(table[3][2],0);assert.equal(table[3][5],"این مقدار برای تست اتصال Balance Sheets است");
assert.equal(request([zero],"a".repeat(64),"test").ok,true);assert.equal(table.length,4);assert.equal(writes,2);
console.log("PASS: empty connection test, 0 Toman test row with description, auth and retry idempotency");

const backlog=Array.from({length:1250},(_,i)=>({...row,id:require("crypto").createHash("sha256").update("offline-"+i).digest("base64url"),amount:i+1}));
const before=table.length;
for(let i=0;i<backlog.length;i+=50){
  const batch=backlog.slice(i,i+50);
  assert.equal(request(batch).ok,true);
  // Simulate response lost after commit and repeat every batch.
  assert.equal(request(batch).ok,true);
}
assert.equal(table.length,before+1250);
assert.equal(new Set(notes.slice(before)).size,1250);
assert.equal(request(backlog.slice(0,51)).ok,false);
console.log("PASS: 1,250 offline withdrawals, 25 batches, replay of each batch without duplicates");

const nextFree=table.length+1;
table.push([],[],[],[]);notes.push("","","","");
formulaRows.add(nextFree+1);
const hole=[{...row,id:"C".repeat(43)},{...row,id:"D".repeat(43)}];
assert.equal(request(hole).ok,true);
assert.equal(table[nextFree-1][2],row.amount);
assert.equal(table[nextFree+1][2],row.amount);
assert.equal(table[nextFree].length,0);
console.log("PASS: empty slots before distant formulas, non-contiguous batch, formula preservation");

let extra={...row,id:"E".repeat(43),fullDate:"1405/10/05",time:"12:40:15",destination:"پذیرنده آزمایشی"};
assert.equal(request([extra]).ok,true);
let ex=notes.findIndex(x=>x.endsWith(extra.id));
assert.deepEqual(table[ex].slice(6,9),["1405/10/05","12:40:15","پذیرنده آزمایشی"]);
assert.equal(request([{...extra,id:"F".repeat(43),fullDate:"1405/11/05"}]).ok,false);
assert.equal(request([{...extra,id:"G".repeat(43),time:"25:40"}]).ok,false);
assert.equal(request([extra]).ok,true);
console.log("PASS: extended date, clock and destination, legacy requests, invalid date/time and replay");

const digest=s=>require("crypto").createHash("sha256").update(s).digest("base64url");
const phoneA=digest("phoneA"), phoneB=digest("phoneB"), phoneC=digest("phoneC");
const fp=digest("bank-account-clock-body-balance");
const a={...row,id:digest("A1"),device:phoneA,fingerprint:fp};
const b={...row,id:digest("B1"),device:phoneB,fingerprint:fp};
const start=table.length;
assert.equal(request([a]).ok,true);
assert.equal(request([b]).ok,true);
assert.equal(table.length,start+1);
const ix=notes.findIndex(n=>n.includes(a.id));
assert.ok(notes[ix].includes(b.id)); assert.equal(table[ix][2],row.amount);
table[ix][3]="manual classification";
assert.equal(request([b]).ok,true);
assert.equal(table[ix][3],"manual classification");
assert.equal(request([{...a,id:digest("A2"),fingerprint:digest("other balance")}]).ok,true);
assert.equal(table.length,start+2);
assert.equal(request([{...a,id:digest("A3")}]).ok,true); // same-device distinct local ID
assert.equal(table.length,start+3);
assert.equal(request([{...a,id:digest("C1"),device:phoneC}]).ok,true); // ambiguous, retain
assert.equal(table.length,start+4);
let old={...row,id:digest("legacy")};
assert.equal(request([old]).ok,true);
const legacyIndex=notes.findIndex(n=>n.endsWith(old.id));
assert.equal(request([{...old,device:phoneA,fingerprint:digest("legacy-fp")}]).ok,true);
assert.equal(request([{...old,id:digest("legacy-B"),device:phoneB,fingerprint:digest("legacy-fp")}]).ok,true);
assert.ok(notes[legacyIndex].includes(digest("legacy-B")));
assert.equal(table[legacyIndex][2],old.amount);
assert.equal(request([{...row,id:digest("bad"),device:phoneA}]).ok,false);
assert.equal(request([{...zero,id:digest("test-v2"),device:phoneA,fingerprint:fp}],"a".repeat(64),"test").ok,false);
const batchStart=table.length;
const sharedBatch=digest("batch");
assert.equal(request([{...a,id:digest("batch-A"),fingerprint:sharedBatch},{...b,id:digest("batch-B"),fingerprint:sharedBatch}]).ok,true);
assert.equal(table.length,batchStart+1);
assert.equal(request([{...a,id:digest("batch-A"),fingerprint:sharedBatch},{...b,id:digest("batch-B"),fingerprint:sharedBatch}]).ok,true);
assert.equal(table.length,batchStart+1);
console.log("PASS: cross-device dedup, same-amount different events, same-device distinct events, ambiguous matches, legacy replay, atomic alias notes and batch replay");
