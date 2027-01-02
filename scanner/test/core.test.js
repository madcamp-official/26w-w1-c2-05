import test from 'node:test'
import assert from 'node:assert/strict'
import {classify,flags} from '../public/core.js'
test('link',()=>assert.equal(classify('https://example.org/a').host,'example.org'))
test('unsafe input',()=>{for(const x of ['javascript:alert(1)','https://example.org@other.test','data:text/html,x','file:///a','intent://x'])assert.ok(!classify(x).url)})
test('wifi',()=>assert.equal(classify('WIFI:T:WPA;S:camp;P:a\\;bc;;').fields.P,'a;bc'))
test('phone',()=>assert.equal(classify('tel:123').kind,'전화번호'))
test('flags',()=>assert.equal(flags('http://bit.ly/file.apk').length,3))
