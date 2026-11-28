const test=require('node:test'),assert=require('node:assert/strict'),E=require('../app/src/main/assets/extra.js'),R=require('./fixtures/rectification.js');
test('Chinese lunar year boundary',()=>{assert.equal(E.eastern('1984-03-04').animal,'Крыса');assert.equal(E.eastern('1984-03-04').element,'Дерево');assert.equal(E.eastern('1984-01-01').animal,'Свинья')});
test('neutral without chart',()=>assert.equal(E.theme(null,[]).day,'neutral'));
const chart={asc:232,planets:[{name:'Sun',lon:343},{name:'Moon',lon:355}]};
test('personal palette',()=>{const t=E.theme(chart,null);assert.equal(t.sign,11);assert.equal(t.asc,7);assert.equal(t.day,'neutral')});
test('daily focus theme',()=>assert.equal(E.theme(chart,[{type:'напряжение',orb:0},{type:'напряжение',orb:0}]).day,'focus'));
test('rectification score and holdout',()=>{const e=Array.from({length:5},(_,i)=>({date:`200${i}-01-01`,type:'marriage'}));const r=R.rank([{time:'00:00',date:'a'},{time:'00:01',date:'b'}],e,()=>({planets:[{name:'Venus',lon:180}]}),d=>d==='a'?0:10);assert.equal(r[0].time,'00:00');assert.equal(r[0].score,100);assert.equal(r[0].holdout,100)});
test('rectification rejects insufficient events',()=>assert.throws(()=>R.rectify({events:[]},()=>{},()=>{})));
