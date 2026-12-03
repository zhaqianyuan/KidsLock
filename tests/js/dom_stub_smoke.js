'use strict';

const assert = require('assert');
const {createDocument} = require('./dom_stub.js');

const doc = createDocument(`
<template id="cardTpl">
  <div class="card">
    <span data-field="name"></span>
    <button data-action="rename" title="重命名"></button>
  </div>
</template>
`);

const tpl = doc.getElementById('cardTpl');
const node = tpl.content.firstElementChild.cloneNode(true);
node.querySelector('[data-field="name"]').textContent = '客厅电视';
node.querySelector('[data-action="rename"]').classList.add('active');

assert.strictEqual(node.querySelector('[data-field="name"]').textContent, '客厅电视');
assert.ok(node.querySelector('[data-action="rename"]').classList.contains('active'));
assert.strictEqual(node.className, 'card');

const frag = doc.createDocumentFragment();
frag.appendChild(node.cloneNode(true));
assert.strictEqual(frag.firstElementChild.className, 'card');
console.log('ALL OK');
