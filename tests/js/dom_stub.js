'use strict';

/**
 * 极简 DOM stub，供 Node 冒烟测试使用：
 * - createElement / createTextNode / createDocumentFragment
 * - template.content.firstElementChild.cloneNode(true)
 * - querySelector / querySelectorAll 支持 [attr="v"]、.class、tag
 * - classList / setAttribute / appendChild / textContent
 */

function Node(tag) {
  this.tagName = String(tag || '').toLowerCase();
  this.nodeType = this.tagName === '#text' ? 3 : (this.tagName === '#fragment' ? 11 : 1);
  this.attributes = {};
  this.children = [];
  this.parentNode = null;
  this._text = '';
  this.style = {};
  var self = this;
  this.classList = {
    add: function (name) {
      var list = (self.attributes.class || '').split(/\s+/).filter(Boolean);
      if (list.indexOf(name) < 0) list.push(name);
      self.attributes.class = list.join(' ');
    },
    remove: function (name) {
      var list = (self.attributes.class || '').split(/\s+/).filter(Boolean);
      self.attributes.class = list.filter(function (x) { return x !== name; }).join(' ');
    },
    contains: function (name) {
      return (self.attributes.class || '').split(/\s+/).indexOf(name) >= 0;
    },
    toggle: function (name, on) {
      var has = this.contains(name);
      var want = on === undefined ? !has : !!on;
      if (want) this.add(name); else this.remove(name);
      return want;
    }
  };
}

Object.defineProperty(Node.prototype, 'className', {
  get: function () { return this.attributes.class || ''; },
  set: function (v) { this.attributes.class = String(v || ''); }
});

Object.defineProperty(Node.prototype, 'textContent', {
  get: function () {
    return this._text + this.children.map(function (c) { return c.textContent; }).join('');
  },
  set: function (v) {
    this._text = v == null ? '' : String(v);
    this.children = [];
  }
});

Object.defineProperty(Node.prototype, 'firstElementChild', {
  get: function () {
    return this.children.filter(function (c) { return c.tagName && c.tagName.charAt(0) !== '#'; })[0] || null;
  }
});

Node.prototype.appendChild = function (node) {
  if (!node) return node;
  if (node.tagName === '#fragment') {
    node.children.slice().forEach(this.appendChild, this);
    node.children = [];
    return node;
  }
  node.parentNode = this;
  this.children.push(node);
  return node;
};

Node.prototype.insertBefore = function (node, ref) {
  var i = this.children.indexOf(ref);
  node.parentNode = this;
  if (i < 0) this.children.push(node); else this.children.splice(i, 0, node);
  return node;
};

Node.prototype.setAttribute = function (name, value) {
  this.attributes[String(name)] = String(value);
};
Node.prototype.getAttribute = function (name) {
  var v = this.attributes[String(name)];
  return v === undefined ? null : v;
};
Node.prototype.removeAttribute = function (name) {
  delete this.attributes[String(name)];
};
Node.prototype.cloneNode = function (deep) {
  var copy = new Node(this.tagName);
  copy.attributes = Object.assign({}, this.attributes);
  copy._text = this._text;
  copy.style = Object.assign({}, this.style);
  if (deep) {
    this.children.forEach(function (c) { copy.appendChild(c.cloneNode(true)); });
  }
  return copy;
};

Node.prototype.querySelector = function (selector) {
  return this.querySelectorAll(selector)[0] || null;
};

Node.prototype.querySelectorAll = function (selector) {
  var out = [];
  var match = matchSelector(selector);
  (function walk(node) {
    node.children.forEach(function (child) {
      if (child.tagName === '#text') return;
      if (match(child)) out.push(child);
      walk(child);
    });
  })(this);
  return out;
};

function matchSelector(selector) {
  var text = String(selector || '').trim();
  if (!text) return function () { return false; };
  if (text.charAt(0) === '.') {
    var cls = text.slice(1);
    return function (n) { return n.classList.contains(cls); };
  }
  if (text.charAt(0) === '#') {
    var id = text.slice(1);
    return function (n) { return n.getAttribute('id') === id; };
  }
  var attr = text.match(/^\[([\w-]+)(?:="([^"]*)")?\]$/);
  if (attr) {
    var name = attr[1];
    var value = attr[2];
    return function (n) {
      var v = n.getAttribute(name);
      return value === undefined ? v !== null : v === value;
    };
  }
  return function (n) { return n.tagName === text.toLowerCase(); };
}

var VOID = {br: 1, img: 1, input: 1, hr: 1, meta: 1, link: 1};
var ATTR = /([\w-]+)(?:="([^"]*)")?/g;

function parseFragment(html) {
  var frag = new Node('#fragment');
  var stack = [frag];
  var re = /<([a-zA-Z0-9-]+)([^>]*)>|<\/([a-zA-Z0-9-]+)>|([^<]+)/g;
  var m;
  while ((m = re.exec(html)) !== null) {
    if (m[4] !== undefined) {
      var text = m[4].trim();
      if (text) {
        var tn = new Node('#text');
        tn.textContent = text;
        stack[stack.length - 1].appendChild(tn);
      }
      continue;
    }
    if (m[3]) {
      if (stack.length > 1) stack.pop();
      continue;
    }
    var tag = m[1].toLowerCase();
    var node = new Node(tag);
    var attrs = m[2] || '';
    ATTR.lastIndex = 0;
    var a;
    while ((a = ATTR.exec(attrs)) !== null) {
      if (!a[1]) continue;
      node.setAttribute(a[1], a[2] === undefined ? '' : a[2]);
    }
    stack[stack.length - 1].appendChild(node);
    if (!VOID[tag] && attrs.charAt(attrs.length - 1) !== '/') stack.push(node);
  }
  return frag;
}

function createDocument(templateHtml) {
  var templates = {};
  var html = String(templateHtml || '');
  var re = /<template\s+id="([^"]+)"\s*>([\s\S]*?)<\/template>/gi;
  var m;
  while ((m = re.exec(html)) !== null) {
    var content = parseFragment(m[2]);
    var tpl = new Node('template');
    tpl.content = content;
    templates[m[1]] = tpl;
  }
  return {
    templates: templates,
    createElement: function (tag) { return new Node(tag); },
    createTextNode: function (text) {
      var n = new Node('#text');
      n.textContent = text;
      return n;
    },
    createDocumentFragment: function () { return new Node('#fragment'); },
    getElementById: function (id) { return templates[id] || null; },
    querySelector: function () { return null; },
    querySelectorAll: function () { return []; },
    addEventListener: function () {},
    body: new Node('body'),
    readyState: 'complete'
  };
}

module.exports = {Node: Node, createDocument: createDocument, parseFragment: parseFragment};
