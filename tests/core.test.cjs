const test=require('node:test');const assert=require('node:assert/strict');const C=require('../app/src/main/assets/core.js');
test('zodiac wraps',()=>{assert.equal(C.sign(360),'Овен');assert.equal(C.sign(-1),'Рыбы')});
test('numerology',()=>{assert.deepEqual(C.numerology('1984-03-04','2026-11-27'),{life:2,universal:3,personalYear:8,personalDay:1})});
test('biorhythm origin',()=>assert.deepEqual(C.bio('2000-01-01','2000-01-01'),[50,50,50]));
test('angular wrap and square',()=>{assert.equal(C.aspects([{name:'Sun',lon:359}],[{name:'Moon',lon:1}])[0].orb,2);assert.equal(C.aspects([{name:'Sun',lon:90}],[{name:'Moon',lon:0}])[0].label,'квадрат')});
test('historical Moscow zone',()=>assert.equal(C.instant('1984-03-04','00:10','Europe/Moscow'),'1984-03-03T21:10:00.000Z'));
test('DST ambiguity is rejected',()=>assert.throws(()=>C.instant('2024-10-27','02:30','Europe/Berlin')));
test('missing or blank timezone is not replaced by host timezone',()=>{for(const zone of [undefined,null,'','  '])assert.throws(()=>C.instant('1984-03-04','00:10',zone),/часовой пояс/)});
