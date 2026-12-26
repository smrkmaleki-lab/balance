
const assert=require("assert");
const vm=require("vm");
let table=[["تاریخ","ماه","مقدار","دسته بندی","زیر دسته بندی","توضیحات"],[1,"دی",100,"manual","", "note"]], notes=["",""], writes=0, locked=false;
const sheet={getSheetId:()=>2,getLastRow:()=>table.length,getMaxRows:()=>1000,getRange:(r,c,n,m)=>({getValues:()=>table.slice(r-1,r-1+n).map(x=>Array.from({length:m},(_,i)=>x[c-1+i]??"")),getNotes:()=>notes.slice(r-1,r-1+n).map(x=>[x]),getFormulas:()=>Array.from({length:n},()=>Array(m).fill(""))})};
const ctx={ContentService:{MimeType:{JSON:"json"},createTextOutput:x=>({setMimeType(){return JSON.parse(x)}})},PropertiesService:{getScriptProperties:()=>({getProperty:k=>k==="SYNC_TOKEN"?"a".repeat(64):"test"})},LockService:{getScriptLock:()=>({tryLock:()=>{locked=true;return true},hasLock:()=>locked,releaseLock:()=>{locked=false}})},SpreadsheetApp:{openById:()=>({getSheetByName:n=>n==="جزئیات هزینه ها"?sheet:null})},Sheets:{Spreadsheets:{batchUpdate:(data)=>{writes++;let u=data.requests.at(-1).updateCells;assert.equal(u.start.rowIndex,table.length);for(let r of u.rows){table.push(r.values.map(v=>v.userEnteredValue.numberValue??v.userEnteredValue.stringValue));notes.push(r.values[2].note)}}}}};
vm.createContext(ctx);
vm.runInContext(require("fs").readFileSync(require("path").join(__dirname,"Code.gs"),"utf8"),ctx);
const request=(rows,token="a".repeat(64))=>ctx.doPost({postData:{contents:JSON.stringify({rows,token})}});
let row={id:"A".repeat(43),day:5,month:"دی",amount:123.4};
assert.equal(request([row],"wrong").ok,false);
assert.equal(request([{...row,amount:-1}]).ok,false);
assert.equal(request([row]).ok,true);assert.equal(table.length,3);assert.equal(table[1][3],"manual");assert.equal(table[2][2],123.4);assert.equal(request([row]).ok,true);assert.equal(table.length,3);assert.equal(writes,1);
console.log("PASS: auth, validation, append, manual preservation, retry idempotency");
