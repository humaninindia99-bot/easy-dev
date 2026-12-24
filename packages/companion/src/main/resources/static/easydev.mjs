#!/usr/bin/env bun
// @bun
var __esm = (fn, res, err) => () => {
  if (fn)
    try {
      res = fn(fn = 0);
    } catch (e) {
      err = [e];
    }
  if (err)
    throw err[0];
  return res;
};

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/core/util.js
function getEnumValues(entries) {
  const numericValues = Object.values(entries).filter((v) => typeof v === "number");
  const values = Object.entries(entries).filter(([k, _]) => numericValues.indexOf(+k) === -1).map(([_, v]) => v);
  return values;
}
function joinValues(array, separator = "|") {
  return array.map((val) => stringifyPrimitive(val)).join(separator);
}
function jsonStringifyReplacer(_, value) {
  if (typeof value === "bigint")
    return value.toString();
  return value;
}

class Cached {
  constructor(getter) {
    this._getter = getter;
    this._value = undefined;
  }
  get value() {
    const getter = this._getter;
    if (getter !== undefined) {
      this._value = getter();
      this._getter = undefined;
    }
    return this._value;
  }
}
function cached(getter) {
  return new Cached(getter);
}
function nullish(input) {
  return input === null || input === undefined;
}
function cleanRegex(source) {
  const start = source.startsWith("^") ? 1 : 0;
  const end = source.endsWith("$") ? source.length - 1 : source.length;
  return source.slice(start, end);
}
function floatSafeRemainder(val, step) {
  const ratio = val / step;
  const roundedRatio = Math.round(ratio);
  const tolerance = 4 * Number.EPSILON * Math.max(Math.abs(ratio), 1);
  if (Math.abs(ratio - roundedRatio) < tolerance)
    return 0;
  return ratio - roundedRatio;
}
function assignProp(target, prop, value) {
  Object.defineProperty(target, prop, {
    value,
    writable: true,
    enumerable: true,
    configurable: true
  });
}
function rawShape(def) {
  const desc = Object.getOwnPropertyDescriptor(def, "shape");
  return desc?.get ? desc.get.raw : desc?.value;
}
function sourceShape(schema) {
  return rawShape(schema._zod.def) ?? schema._zod.def.shape;
}
function deferProp(target, key, getter) {
  Object.defineProperty(target, key, {
    get() {
      const value = getter();
      assignProp(this, key, value);
      return value;
    },
    enumerable: true,
    configurable: true
  });
}
function putProp(target, key, value) {
  if (key in target)
    assignProp(target, key, value);
  else
    target[key] = value;
}
function mirrorShape(target, source, keys, wrap) {
  const raw = sourceShape(source);
  for (const key of keys) {
    const desc = Object.getOwnPropertyDescriptor(raw, key);
    if (!desc.enumerable)
      continue;
    if (desc.get) {
      deferProp(target, key, () => {
        const value = source._zod.def.shape[key];
        return wrap ? wrap(value, key) : value;
      });
    } else
      putProp(target, key, wrap ? wrap(desc.value, key) : desc.value);
  }
}
function mirrorProps(target, source) {
  for (const key of Reflect.ownKeys(source)) {
    const desc = Object.getOwnPropertyDescriptor(source, key);
    if (!desc.enumerable)
      continue;
    if (desc.get)
      deferProp(target, key, () => source[key]);
    else
      putProp(target, key, desc.value);
  }
}
function mergeDefs(...defs) {
  const mergedDescriptors = {};
  for (const def of defs) {
    const descriptors = Object.getOwnPropertyDescriptors(def);
    Object.assign(mergedDescriptors, descriptors);
  }
  return Object.defineProperties({}, mergedDescriptors);
}
function esc(str) {
  return JSON.stringify(str);
}
function slugify(input) {
  return input.toLowerCase().trim().replace(/[^\w\s-]/g, "").replace(/[\s_-]+/g, "-").replace(/^-+|-+$/g, "");
}
function isObject(data) {
  return typeof data === "object" && data !== null && !Array.isArray(data);
}
function isPlainObject(o) {
  if (isObject(o) === false)
    return false;
  const ctor = o.constructor;
  if (ctor === undefined)
    return true;
  if (typeof ctor !== "function")
    return true;
  const prot = ctor.prototype;
  if (isObject(prot) === false)
    return false;
  if (Object.prototype.hasOwnProperty.call(prot, "isPrototypeOf") === false) {
    return false;
  }
  return true;
}
function shallowClone(o) {
  if (isPlainObject(o))
    return { ...o };
  if (Array.isArray(o))
    return [...o];
  if (o instanceof Map)
    return new Map(o);
  if (o instanceof Set)
    return new Set(o);
  return o;
}
function escapeRegex(str) {
  return str.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}
function clone(inst, def, params) {
  const cl = new inst._zod.constr(def ?? inst._zod.def);
  if (!def || params?.parent)
    cl._zod.parent = inst;
  return cl;
}
function normalizeParams(_params) {
  const params = _params;
  if (!params)
    return {};
  if (typeof params === "string")
    return { error: () => params };
  if (params?.message !== undefined) {
    if (params?.error !== undefined)
      throw new Error("Cannot specify both `message` and `error` params");
    params.error = params.message;
  }
  delete params.message;
  if (typeof params.error === "string")
    return { ...params, error: () => params.error };
  return params;
}
function stringifyPrimitive(value) {
  if (typeof value === "bigint")
    return value.toString() + "n";
  if (typeof value === "string")
    return `"${value}"`;
  return `${value}`;
}
function optionalKeys(shape) {
  return Object.keys(shape).filter((k) => {
    return shape[k]._zod.optin !== undefined && shape[k]._zod.optout === "optional";
  });
}
function pick(schema, mask) {
  const currDef = schema._zod.def;
  const checks = currDef.checks;
  const hasChecks = checks && checks.length > 0;
  if (hasChecks) {
    throw new Error(".pick() cannot be used on object schemas containing refinements");
  }
  const newShape = {};
  mirrorShape(newShape, schema, maskedKeys(schema, mask));
  return clone(schema, mergeDefs(currDef, { shape: newShape, checks: [] }));
}
function maskedKeys(schema, mask) {
  const raw = sourceShape(schema);
  const keys = [];
  for (const key of Reflect.ownKeys(mask)) {
    if (!Object.getOwnPropertyDescriptor(raw, key)?.enumerable) {
      throw new Error(`Unrecognized key: "${String(key)}"`);
    }
    if (mask[key])
      keys.push(key);
  }
  return keys;
}
function omit(schema, mask) {
  const currDef = schema._zod.def;
  const checks = currDef.checks;
  const hasChecks = checks && checks.length > 0;
  if (hasChecks) {
    throw new Error(".omit() cannot be used on object schemas containing refinements");
  }
  const omitted = new Set(maskedKeys(schema, mask));
  const newShape = {};
  mirrorShape(newShape, schema, Reflect.ownKeys(sourceShape(schema)).filter((key) => !omitted.has(key)));
  return clone(schema, mergeDefs(currDef, { shape: newShape, checks: [] }));
}
function extend(schema, shape) {
  if (!isPlainObject(shape)) {
    throw new Error("Invalid input to extend: expected a plain object");
  }
  const checks = schema._zod.def.checks;
  const hasChecks = checks && checks.length > 0;
  if (hasChecks) {
    const existingShape = sourceShape(schema);
    for (const key of Reflect.ownKeys(shape)) {
      if (Object.getOwnPropertyDescriptor(existingShape, key) !== undefined) {
        throw new Error("Cannot overwrite keys on object schemas containing refinements. Use `.safeExtend()` instead.");
      }
    }
  }
  return clone(schema, mergeDefs(schema._zod.def, { shape: extended(schema, shape) }));
}
function extended(schema, shape) {
  const newShape = {};
  mirrorShape(newShape, schema, Reflect.ownKeys(sourceShape(schema)));
  mirrorProps(newShape, shape);
  return newShape;
}
function safeExtend(schema, shape) {
  if (!isPlainObject(shape)) {
    throw new Error("Invalid input to safeExtend: expected a plain object");
  }
  return clone(schema, mergeDefs(schema._zod.def, { shape: extended(schema, shape) }));
}
function merge(a, b) {
  if (!b?._zod?.def) {
    throw new Error("Invalid input to merge: expected an object schema. To merge a plain shape, use `.extend()`.");
  }
  if (a._zod.def.checks?.length) {
    throw new Error(".merge() cannot be used on object schemas containing refinements. Use .safeExtend() instead.");
  }
  const newShape = {};
  mirrorShape(newShape, a, Reflect.ownKeys(sourceShape(a)));
  mirrorShape(newShape, b, Reflect.ownKeys(sourceShape(b)));
  const def = mergeDefs(a._zod.def, {
    shape: newShape,
    get catchall() {
      return b._zod.def.catchall;
    },
    checks: b._zod.def.checks ?? []
  });
  return clone(a, def);
}
function partial(Class, schema, mask, name = "partial") {
  const currDef = schema._zod.def;
  const checks = currDef.checks;
  const hasChecks = checks && checks.length > 0;
  if (hasChecks) {
    throw new Error(`.${name}() cannot be used on object schemas containing refinements`);
  }
  const selected = mask ? new Set(maskedKeys(schema, mask)) : undefined;
  const newShape = {};
  mirrorShape(newShape, schema, Reflect.ownKeys(sourceShape(schema)), Class && ((value, key) => selected && !selected.has(key) ? value : new Class({ type: "optional", innerType: value })));
  return clone(schema, mergeDefs(schema._zod.def, { shape: newShape, checks: [] }));
}
function required(Class, schema, mask) {
  const selected = mask ? new Set(maskedKeys(schema, mask)) : undefined;
  const newShape = {};
  mirrorShape(newShape, schema, Reflect.ownKeys(sourceShape(schema)), (value, key) => selected && !selected.has(key) ? value : new Class({ type: "nonoptional", innerType: value }));
  return clone(schema, mergeDefs(schema._zod.def, { shape: newShape }));
}
function aborted(x, startIndex = 0) {
  if (x.aborted === true)
    return true;
  for (let i = startIndex;i < x.issues.length; i++) {
    if (x.issues[i]?.continue !== true) {
      return true;
    }
  }
  return false;
}
function explicitlyAborted(x, startIndex = 0) {
  if (x.aborted === true)
    return true;
  for (let i = startIndex;i < x.issues.length; i++) {
    if (x.issues[i]?.continue === false) {
      return true;
    }
  }
  return false;
}
function prefixIssues(path, issues) {
  return issues.map((iss) => {
    var _a;
    (_a = iss).path ?? (_a.path = []);
    iss.path.unshift(path);
    return iss;
  });
}
function unwrapMessage(message) {
  return typeof message === "string" ? message : message?.message;
}
function sizeCaps(defChecks) {
  const caps = [];
  for (const ch of defChecks ?? []) {
    const d = ch._zod.def;
    if (!/_(length|size)$|_equals$/.test(d.check))
      break;
    const max = d.maximum ?? d.length ?? d.size;
    if (max >= 0)
      caps.push([max, ch]);
  }
  return caps;
}
function attachSchema(issues, start, inst) {
  var _a;
  for (let i = start;i < issues.length; i++) {
    (_a = issues[i]).schema ?? (_a.schema = inst);
  }
}
function finalizeIssue(iss, ctx, config) {
  var _a;
  const traits = iss.inst?._zod?.traits;
  if (traits?.has("$ZodType")) {
    if (traits.has("$ZodCheck"))
      (_a = iss).schema ?? (_a.schema = iss.inst);
    else
      iss.schema = iss.inst;
  }
  const schemaError = iss.schema !== iss.inst ? iss.schema?._zod.def?.error : undefined;
  const message = iss.message ? iss.message : unwrapMessage(iss.inst?._zod.def?.error?.(iss)) ?? unwrapMessage(schemaError?.(iss)) ?? unwrapMessage(ctx?.error?.(iss)) ?? unwrapMessage(config.customError?.(iss)) ?? unwrapMessage(config.localeError?.(iss)) ?? "Invalid input";
  const full = {};
  for (const k of Object.keys(iss)) {
    if (k === "inst" || k === "schema" || k === "continue" || k === "input" || k === "__proto__")
      continue;
    full[k] = iss[k];
  }
  full.path ?? (full.path = []);
  full.message = message;
  if (ctx?.reportInput) {
    full.input = iss.input;
  }
  return full;
}
function codePointLength(str) {
  const units = str.length;
  if (!highSurrogate.test(str))
    return units;
  let count = units;
  for (let i = 0;i < units - 1; i++) {
    if ((str.charCodeAt(i) & 64512) === 55296 && (str.charCodeAt(i + 1) & 64512) === 56320) {
      count--;
      i++;
    }
  }
  return count;
}
function getLengthableOrigin(input) {
  if (Array.isArray(input))
    return "array";
  if (typeof input === "string")
    return "string";
  return "unknown";
}
function parsedType(data) {
  const t = typeof data;
  switch (t) {
    case "number": {
      return Number.isNaN(data) ? "nan" : "number";
    }
    case "object": {
      if (data === null) {
        return "null";
      }
      if (Array.isArray(data)) {
        return "array";
      }
      const obj = data;
      if (obj && Object.getPrototypeOf(obj) !== Object.prototype && "constructor" in obj && obj.constructor) {
        return obj.constructor.name;
      }
    }
  }
  return t;
}
function issue(...args) {
  const [iss, input, inst] = args;
  if (typeof iss === "string") {
    return {
      message: iss,
      code: "custom",
      input,
      inst
    };
  }
  return { ...iss };
}
function members(proto, table) {
  for (const key in table) {
    const desc = Object.getOwnPropertyDescriptor(table, key);
    if (desc.get)
      Object.defineProperty(proto, key, { ...desc, enumerable: false });
    else
      defineBound(proto, key, desc.value);
  }
}
function own(inst, key, value, enumerable = true) {
  Object.defineProperty(inst, key, { configurable: true, writable: true, enumerable, value });
  return value;
}
function hide(inst, key, value) {
  return own(inst, key, value, false);
}
function derived(computes, table) {
  for (const key in computes) {
    const compute = computes[key];
    Object.defineProperty(table, key, {
      configurable: true,
      enumerable: true,
      get() {
        return own(this, key, compute(this));
      },
      set(value) {
        own(this, key, value);
      }
    });
  }
  return table;
}
function defineBound(proto, key, fn) {
  Object.defineProperty(proto, key, {
    configurable: true,
    get() {
      return this == null ? fn : own(this, key, fn.bind(this));
    },
    set(value) {
      own(this, key, value);
    }
  });
}
function claim(inst, sentinel) {
  const proto = Object.getPrototypeOf(inst);
  return sentinel in proto ? undefined : proto;
}
function defineLazyInternal(inst, key, compute) {
  const proto = Object.getPrototypeOf(inst._zod);
  if (key in proto && installing !== inst._zod) {
    installing = undefined;
    return;
  }
  installing = inst._zod;
  Object.defineProperty(proto, key, {
    configurable: true,
    get() {
      Object.defineProperty(this, key, breaker);
      const outer = broke;
      broke = false;
      try {
        const value = compute(this);
        if (broke)
          delete this[key];
        else
          Object.defineProperty(this, key, { configurable: true, writable: true, value });
        broke = broke || outer;
        return value;
      } catch (err) {
        delete this[key];
        broke = broke || outer;
        throw err;
      }
    },
    set(value) {
      Object.defineProperty(this, key, { configurable: true, writable: true, value });
    }
  });
}
function installLazyProp(inst, key, make, enumerable) {
  const proto = claim(inst, key);
  if (!proto)
    return;
  Object.defineProperty(proto, key, {
    configurable: true,
    get() {
      const desc = { configurable: true, writable: true, enumerable, value: undefined };
      Object.defineProperty(this, key, desc);
      desc.value = make(this);
      Object.defineProperty(this, key, desc);
      return desc.value;
    },
    set(value) {
      Object.defineProperty(this, key, { configurable: true, writable: true, enumerable, value });
    }
  });
}
function constantCatch(value) {
  const fn = () => value;
  fn[CONSTANT_CATCH] = true;
  return fn;
}
var captureStackTrace, allowsEval, propertyKeyTypes, NUMBER_FORMAT_RANGES, BIGINT_FORMAT_RANGES, highSurrogate, installing, broke = false, breaker, CONSTANT_CATCH = "~constantCatch";
var init_util = __esm(() => {
  init_core();
  captureStackTrace = "captureStackTrace" in Error ? Error.captureStackTrace : (..._args) => {};
  allowsEval = /* @__PURE__ */ cached(() => {
    if (globalConfig.jitless) {
      return false;
    }
    if (typeof navigator !== "undefined" && navigator?.userAgent?.includes("Cloudflare")) {
      return false;
    }
    try {
      const F = Function;
      new F("");
      return true;
    } catch (_) {
      return false;
    }
  });
  propertyKeyTypes = /* @__PURE__ */ new Set(["string", "number", "symbol"]);
  NUMBER_FORMAT_RANGES = /* @__PURE__ */ (() => ({
    safeint: [Number.MIN_SAFE_INTEGER, Number.MAX_SAFE_INTEGER],
    int32: [-2147483648, 2147483647],
    uint32: [0, 4294967295],
    float32: [-340282346638528860000000000000000000000, 340282346638528860000000000000000000000],
    float64: [-Number.MAX_VALUE, Number.MAX_VALUE]
  }))();
  BIGINT_FORMAT_RANGES = {
    int64: [/* @__PURE__ */ BigInt("-9223372036854775808"), /* @__PURE__ */ BigInt("9223372036854775807")],
    uint64: [/* @__PURE__ */ BigInt(0), /* @__PURE__ */ BigInt("18446744073709551615")]
  };
  highSurrogate = /[\uD800-\uDBFF]/;
  breaker = {
    configurable: true,
    get() {
      broke = true;
      return;
    }
  };
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/core/core.js
function newError(Definition) {
  const E = _E;
  if (E) {
    const saved = E.stackTraceLimit;
    if (typeof saved === "number") {
      try {
        E.stackTraceLimit = 0;
      } catch {
        _E = null;
        return new Definition;
      }
      try {
        return new Definition;
      } finally {
        E.stackTraceLimit = saved;
      }
    }
  }
  return new Definition;
}
function $constructor(name, initializer, proto, params) {
  const zodProto = {};
  function Internals(def) {
    this.def = def;
    this.constr = _;
    this.traits = new Set;
  }
  Internals.prototype = zodProto;
  const protoMembers = proto;
  const initialized = protoMembers && new WeakSet;
  function init(inst, def) {
    if (!inst._zod) {
      _zodDesc.value = new Internals(def);
      try {
        Object.defineProperty(inst, "_zod", _zodDesc);
      } finally {
        _zodDesc.value = undefined;
      }
    } else if (inst._zod.traits.has(name)) {
      return;
    }
    inst._zod.traits.add(name);
    initializer(inst, def);
    if (initialized) {
      const own = Object.getPrototypeOf(inst);
      const ctorProto = inst._zod.constr.prototype;
      let up = own;
      while (up && up !== ctorProto)
        up = Object.getPrototypeOf(up);
      const target = up ?? own;
      if (!initialized.has(target)) {
        initialized.add(target);
        members(target, protoMembers);
      }
    }
    const proto = _.prototype;
    for (const k in proto) {
      if (!Object.prototype.hasOwnProperty.call(proto, k))
        continue;
      if (!(k in inst)) {
        inst[k] = proto[k].bind(inst);
      }
    }
  }
  const Parent = params?.Parent ?? Object;

  class Definition extends Parent {
  }
  Object.defineProperty(Definition, "name", { value: name });
  function _(def) {
    const inst = params?.Parent ? newError(Definition) : this;
    init(inst, def);
    const deferred = inst._zod.deferred;
    if (deferred) {
      for (const fn of deferred) {
        fn();
      }
      inst._zod.deferred = undefined;
    }
    const pp = globalThis.__zod_globalConfig?.postProcessor;
    if (pp)
      pp(inst);
    return inst;
  }
  Object.defineProperty(_, "init", { value: init });
  Object.defineProperty(_, Symbol.hasInstance, {
    value: (inst) => {
      if (params?.Parent && inst instanceof params.Parent)
        return true;
      return inst?._zod?.traits?.has(name);
    }
  });
  Object.defineProperty(_, "name", { value: name });
  return _;
}
function config(newConfig) {
  if (newConfig)
    Object.assign(globalConfig, newConfig);
  return globalConfig;
}
var _a, _zodDesc, _E, $ZodAsyncError, $ZodEncodeError, globalConfig;
var init_core = __esm(() => {
  init_util();
  _zodDesc = { value: undefined, enumerable: false };
  _E = "captureStackTrace" in Error ? Error : null;
  $ZodAsyncError = class $ZodAsyncError extends Error {
    constructor() {
      super(`Encountered Promise during synchronous parse. Use .parseAsync() instead.`);
    }
  };
  $ZodEncodeError = class $ZodEncodeError extends Error {
    constructor(name) {
      super(`Encountered unidirectional transform during encode: ${name}`);
      this.name = "ZodEncodeError";
    }
  };
  (_a = globalThis).__zod_globalConfig ?? (_a.__zod_globalConfig = {});
  globalConfig = globalThis.__zod_globalConfig;
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/core/errors.js
function _getMessage() {
  const internals = this._zod;
  internals.message ?? (internals.message = JSON.stringify(internals.def, jsonStringifyReplacer, 2));
  return internals.message;
}
function _setMessage(value) {
  this._zod.message = value;
}
function node(obj, key, make) {
  if (!Object.prototype.hasOwnProperty.call(obj, key)) {
    if (key === "__proto__") {
      Object.defineProperty(obj, key, { value: make(), writable: true, enumerable: true, configurable: true });
    } else {
      obj[key] = make();
    }
  }
  return obj[key];
}
function flattenError(error, mapper = (issue) => issue.message) {
  const fieldErrors = {};
  const formErrors = [];
  for (const sub of error.issues) {
    if (sub.path.length > 0) {
      node(fieldErrors, sub.path[0], () => []).push(mapper(sub));
    } else {
      formErrors.push(mapper(sub));
    }
  }
  return { formErrors, fieldErrors };
}
function formatError(error, mapper = (issue) => issue.message) {
  const fieldErrors = { _errors: [] };
  const processError = (error, path = []) => {
    for (const issue of error.issues) {
      if (issue.code === "invalid_union" && issue.errors.length) {
        issue.errors.map((issues) => processError({ issues }, [...path, ...issue.path]));
      } else if (issue.code === "invalid_key") {
        processError({ issues: issue.issues }, [...path, ...issue.path]);
      } else if (issue.code === "invalid_element") {
        processError({ issues: issue.issues }, [...path, ...issue.path]);
      } else {
        const fullpath = [...path, ...issue.path];
        if (fullpath.length === 0) {
          fieldErrors._errors.push(mapper(issue));
        } else {
          let curr = fieldErrors;
          let i = 0;
          while (i < fullpath.length) {
            const el = fullpath[i];
            const terminal = i === fullpath.length - 1;
            if (el === "_errors") {
              if (terminal)
                curr._errors.push(mapper(issue));
              i++;
              continue;
            }
            if (!Object.prototype.hasOwnProperty.call(curr, el)) {
              Object.defineProperty(curr, el, {
                value: { _errors: [] },
                enumerable: true,
                writable: true,
                configurable: true
              });
            }
            const node = curr[el];
            if (terminal) {
              node._errors.push(mapper(issue));
            }
            curr = node;
            i++;
          }
        }
      }
    }
  };
  processError(error);
  return fieldErrors;
}
var _messageDesc, _issuesDesc, _installedToString, initializer = (inst, def) => {
  inst.name = "$ZodError";
  _issuesDesc.value = def;
  Object.defineProperty(inst, "issues", _issuesDesc);
  _issuesDesc.value = undefined;
  Object.defineProperty(inst, "message", _messageDesc);
  const proto = Object.getPrototypeOf(inst);
  if (!_installedToString.has(proto)) {
    _installedToString.add(proto);
    Object.defineProperty(proto, "toString", {
      configurable: true,
      enumerable: false,
      get() {
        const value = () => this.message;
        Object.defineProperty(this, "toString", { value, configurable: true, writable: true });
        return value;
      },
      set(value) {
        Object.defineProperty(this, "toString", { value, configurable: true, writable: true });
      }
    });
  }
}, $ZodError, $ZodRealError;
var init_errors = __esm(() => {
  init_core();
  init_util();
  _messageDesc = {
    get: _getMessage,
    set: _setMessage,
    enumerable: true,
    configurable: true
  };
  _issuesDesc = { value: undefined, enumerable: false };
  _installedToString = /* @__PURE__ */ new WeakSet([Object.prototype, Error.prototype]);
  $ZodError = $constructor("$ZodError", initializer);
  $ZodRealError = $constructor("$ZodError", initializer, undefined, {
    Parent: Error
  });
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/core/parse.js
function finalizeParams(callee, params) {
  return { callee: params?.callee ?? callee, Err: params?.Err };
}
function failure(Err, issues, ctx) {
  let error;
  return {
    success: false,
    get error() {
      if (!error) {
        error = new Err(issues.map((iss) => finalizeIssue(iss, ctx, config())));
        issues = undefined;
        ctx = undefined;
      }
      return error;
    },
    set error(e) {
      error = e;
      issues = undefined;
      ctx = undefined;
    }
  };
}
function validateFallback(schema, value, _ctx) {
  const ctx = _ctx ? { ..._ctx, async: false, abortEarly: true } : { async: false, abortEarly: true };
  const fallbackRun = schema._zod.bag.fallbackRun;
  let result;
  if (fallbackRun) {
    ctx[COMPILE_FALLBACK] = true;
    result = fallbackRun({ value, issues: [] }, ctx);
  } else {
    result = schema._zod.run({ value, issues: [] }, ctx);
  }
  if (result instanceof Promise) {
    throw new $ZodAsyncError;
  }
  return result.issues.length === 0;
}
var _parse = (_Err) => {
  const fn = (schema, value, _ctx, _params) => {
    const ctx = _ctx ? { ..._ctx, async: false } : { async: false };
    const result = schema._zod.run({ value, issues: [] }, ctx);
    if (result instanceof Promise) {
      throw new $ZodAsyncError;
    }
    if (result.issues.length) {
      const e = new (_params?.Err ?? _Err)(result.issues.map((iss) => finalizeIssue(iss, ctx, config())));
      captureStackTrace(e, _params?.callee ?? fn);
      throw e;
    }
    return result.value;
  };
  return fn;
}, _parseAsync = (_Err) => {
  const fn = async (schema, value, _ctx, params) => {
    const ctx = _ctx ? { ..._ctx, async: true } : { async: true };
    let result = schema._zod.run({ value, issues: [] }, ctx);
    if (result instanceof Promise)
      result = await result;
    if (result.issues.length) {
      const e = new (params?.Err ?? _Err)(result.issues.map((iss) => finalizeIssue(iss, ctx, config())));
      captureStackTrace(e, params?.callee ?? fn);
      throw e;
    }
    return result.value;
  };
  return fn;
}, _safeParse = (_Err) => (schema, value, _ctx) => {
  const ctx = _ctx ? { ..._ctx, async: false } : { async: false };
  const result = schema._zod.run({ value, issues: [] }, ctx);
  if (result instanceof Promise) {
    throw new $ZodAsyncError;
  }
  return result.issues.length ? failure(_Err, result.issues, ctx) : { success: true, data: result.value };
}, _safeParseAsync = (_Err) => async (schema, value, _ctx) => {
  const ctx = _ctx ? { ..._ctx, async: true } : { async: true };
  let result = schema._zod.run({ value, issues: [] }, ctx);
  if (result instanceof Promise)
    result = await result;
  return result.issues.length ? failure(_Err, result.issues, ctx) : { success: true, data: result.value };
}, COMPILE_INVALID, COMPILE_FALLBACK, validate = (schema, value, _ctx) => {
  const validator = schema._zod.bag.validator;
  if (validator !== undefined) {
    if (validator(value) !== COMPILE_INVALID)
      return true;
    if (validator.definite === true && _ctx === undefined)
      return false;
  }
  return validateFallback(schema, value, _ctx);
}, validateAsync = async (schema, value, _ctx) => {
  const ctx = _ctx ? { ..._ctx, async: true, abortEarly: true } : { async: true, abortEarly: true };
  let result = schema._zod.run({ value, issues: [] }, ctx);
  if (result instanceof Promise)
    result = await result;
  return result.issues.length === 0;
}, _encode = (_Err) => {
  const parse = _parse(_Err);
  const fn = (schema, value, _ctx, _params) => {
    const ctx = _ctx ? { ..._ctx, direction: "backward" } : { direction: "backward" };
    return parse(schema, value, ctx, finalizeParams(fn, _params));
  };
  return fn;
}, _decode = (_Err) => {
  const parse = _parse(_Err);
  const fn = (schema, value, _ctx, _params) => {
    return parse(schema, value, _ctx, finalizeParams(fn, _params));
  };
  return fn;
}, _encodeAsync = (_Err) => {
  const parseAsync = _parseAsync(_Err);
  const fn = async (schema, value, _ctx, _params) => {
    const ctx = _ctx ? { ..._ctx, direction: "backward" } : { direction: "backward" };
    return await parseAsync(schema, value, ctx, finalizeParams(fn, _params));
  };
  return fn;
}, _decodeAsync = (_Err) => {
  const parseAsync = _parseAsync(_Err);
  const fn = async (schema, value, _ctx, _params) => {
    return await parseAsync(schema, value, _ctx, finalizeParams(fn, _params));
  };
  return fn;
}, _safeEncode = (_Err) => (schema, value, _ctx) => {
  const ctx = _ctx ? { ..._ctx, direction: "backward" } : { direction: "backward" };
  return _safeParse(_Err)(schema, value, ctx);
}, _safeDecode = (_Err) => (schema, value, _ctx) => {
  return _safeParse(_Err)(schema, value, _ctx);
}, _safeEncodeAsync = (_Err) => async (schema, value, _ctx) => {
  const ctx = _ctx ? { ..._ctx, direction: "backward" } : { direction: "backward" };
  return _safeParseAsync(_Err)(schema, value, ctx);
}, _safeDecodeAsync = (_Err) => async (schema, value, _ctx) => {
  return _safeParseAsync(_Err)(schema, value, _ctx);
};
var init_parse = __esm(() => {
  init_core();
  init_util();
  COMPILE_INVALID = /* @__PURE__ */ Symbol.for("zod.compile.invalid");
  COMPILE_FALLBACK = /* @__PURE__ */ Symbol.for("zod.compile.fallback");
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/core/regexes.js
function nanoidOfLength(length) {
  return new RegExp(`^[a-zA-Z0-9_-]{${length}}$`);
}
function emoji() {
  return new RegExp(_emoji, "u");
}
function anchor(source) {
  return new RegExp(`^${source}$`);
}
function timeSource(args) {
  const hhmm = `(?:[01]\\d|2[0-3]):[0-5]\\d`;
  const regex = typeof args.precision === "number" ? args.precision === -1 ? `${hhmm}` : args.precision === 0 ? `${hhmm}:[0-5]\\d` : `${hhmm}:[0-5]\\d\\.\\d{${args.precision}}` : args.seconds ? `${hhmm}:[0-5]\\d(?:\\.\\d+)?` : `${hhmm}(?::[0-5]\\d(?:\\.\\d+)?)?`;
  return regex;
}
function time(args) {
  return new RegExp(`^${timeSource(args)}$`);
}
function datetime(args) {
  const opts = ["Z"];
  if (args.offset)
    opts.push(`([+-](?:[01]\\d|2[0-3]):[0-5]\\d)`);
  const qualified = `${timeSource({ precision: args.precision, seconds: true })}(?:${opts.join("|")})`;
  const timeRegex = args.local ? `${qualified}|${timeSource({ precision: args.precision })}` : qualified;
  return new RegExp(`^${dateSource}T(?:${timeRegex})$`);
}
var cuid, cuid2, ulid, xid, ksuid, nanoid, duration, guid, uuid = (version) => {
  if (!version)
    return /^([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}|00000000-0000-0000-0000-000000000000|ffffffff-ffff-ffff-ffff-ffffffffffff)$/;
  return new RegExp(`^([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-${version}[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12})$`);
}, email, _emoji = `^(?=[\\s\\S]*[\\p{Extended_Pictographic}\\p{Regional_Indicator}\\u20E3])[\\p{Extended_Pictographic}\\p{Emoji_Component}]+$`, ipv4, ipv6, cidrv4, cidrv6, base64, base64url, httpProtocol, e164, dateSource = `(?:(?:\\d\\d[2468][048]|\\d\\d[13579][26]|\\d\\d0[48]|[02468][048]00|[13579][26]00)-02-29|\\d{4}-(?:(?:0[13578]|1[02])-(?:0[1-9]|[12]\\d|3[01])|(?:0[469]|11)-(?:0[1-9]|[12]\\d|30)|(?:02)-(?:0[1-9]|1\\d|2[0-8])))`, date, anyString, integer, number, boolean, lowercase, uppercase;
var init_regexes = __esm(() => {
  cuid = /^[cC][0-9a-z]{6,}$/;
  cuid2 = /^[0-9a-z]+$/;
  ulid = /^[0-7][0-9A-HJKMNP-TV-Za-hjkmnp-tv-z]{25}$/;
  xid = /^[0-9a-vA-V]{20}$/;
  ksuid = /^[A-Za-z0-9]{27}$/;
  nanoid = /^[a-zA-Z0-9_-]{21}$/;
  duration = /^P(?:(\d+W)|(?!.*W)(?=\d|T\d)(\d+Y)?(\d+M)?(\d+D)?(T(?=\d)(\d+H)?(\d+M)?(\d+([.,]\d+)?S)?)?)$/;
  guid = /^([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})$/;
  email = /^(?:[A-Za-z0-9_'+\-]+\.)*[A-Za-z0-9_'+\-]*[A-Za-z0-9_+-]@(?:[A-Za-z0-9][A-Za-z0-9\-]*\.)+[A-Za-z]{2,}$/;
  ipv4 = /^(?:(?:25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9][0-9]|[0-9])\.){3}(?:25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9][0-9]|[0-9])$/;
  ipv6 = /^(([0-9a-fA-F]{1,4}:){7}[0-9a-fA-F]{1,4}|([0-9a-fA-F]{1,4}:){1,7}:|([0-9a-fA-F]{1,4}:){1,6}:[0-9a-fA-F]{1,4}|([0-9a-fA-F]{1,4}:){1,5}(:[0-9a-fA-F]{1,4}){1,2}|([0-9a-fA-F]{1,4}:){1,4}(:[0-9a-fA-F]{1,4}){1,3}|([0-9a-fA-F]{1,4}:){1,3}(:[0-9a-fA-F]{1,4}){1,4}|([0-9a-fA-F]{1,4}:){1,2}(:[0-9a-fA-F]{1,4}){1,5}|[0-9a-fA-F]{1,4}:((:[0-9a-fA-F]{1,4}){1,6})|:((:[0-9a-fA-F]{1,4}){1,7}|:))$/;
  cidrv4 = /^((25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9][0-9]|[0-9])\.){3}(25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9][0-9]|[0-9])\/([0-9]|[1-2][0-9]|3[0-2])$/;
  cidrv6 = /^(([0-9a-fA-F]{1,4}:){7}[0-9a-fA-F]{1,4}|([0-9a-fA-F]{1,4}:){1,7}:|([0-9a-fA-F]{1,4}:){1,6}:[0-9a-fA-F]{1,4}|([0-9a-fA-F]{1,4}:){1,5}(:[0-9a-fA-F]{1,4}){1,2}|([0-9a-fA-F]{1,4}:){1,4}(:[0-9a-fA-F]{1,4}){1,3}|([0-9a-fA-F]{1,4}:){1,3}(:[0-9a-fA-F]{1,4}){1,4}|([0-9a-fA-F]{1,4}:){1,2}(:[0-9a-fA-F]{1,4}){1,5}|[0-9a-fA-F]{1,4}:((:[0-9a-fA-F]{1,4}){1,6})|:((:[0-9a-fA-F]{1,4}){1,7}|:))\/(12[0-8]|1[01][0-9]|[1-9]?[0-9])$/;
  base64 = /^$|^(?:[0-9a-zA-Z+/]{4})*(?:(?:[0-9a-zA-Z+/]{2}==)|(?:[0-9a-zA-Z+/]{3}=))?$/;
  base64url = /^(?:[A-Za-z0-9_-]{4})*(?:[A-Za-z0-9_-]{2,3})?$/;
  httpProtocol = /^https?$/;
  e164 = /^\+[1-9]\d{6,14}$/;
  date = /* @__PURE__ */ anchor(dateSource);
  anyString = /^[\s\S]{0,}$/;
  integer = /^-?\d+$/;
  number = /^-?\d+(?:\.\d+)?$/;
  boolean = /^(?:true|false)$/i;
  lowercase = /^[^A-Z]*$/;
  uppercase = /^[^a-z]*$/;
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/core/checks.js
var $ZodCheck, _whenHasLength = (payload) => {
  const val = payload.value;
  return !nullish(val) && val.length !== undefined;
}, numericOriginMap, $ZodCheckLessThan, $ZodCheckGreaterThan, $ZodCheckMultipleOf, $ZodCheckNumberFormat, $ZodCheckMaxLength, $ZodCheckMinLength, $ZodCheckLengthEquals, $ZodCheckStringFormat, $ZodCheckRegex, $ZodCheckLowerCase, $ZodCheckUpperCase, $ZodCheckIncludes, $ZodCheckStartsWith, $ZodCheckEndsWith, $ZodCheckOverwrite;
var init_checks = __esm(() => {
  init_core();
  init_regexes();
  init_util();
  $ZodCheck = /* @__PURE__ */ $constructor("$ZodCheck", (inst, def) => {
    var _a;
    inst._zod ?? (inst._zod = {});
    inst._zod.def = def;
    (_a = inst._zod).onattach ?? (_a.onattach = []);
  });
  numericOriginMap = {
    number: "number",
    bigint: "bigint",
    object: "date"
  };
  $ZodCheckLessThan = /* @__PURE__ */ $constructor("$ZodCheckLessThan", (inst, def) => {
    $ZodCheck.init(inst, def);
    const origin = numericOriginMap[typeof def.value];
    inst._zod.check = (payload) => {
      if (def.inclusive ? payload.value <= def.value : payload.value < def.value) {
        return;
      }
      payload.issues.push({
        origin: numericOriginMap[typeof payload.value] ?? origin,
        code: "too_big",
        maximum: typeof def.value === "object" ? def.value.getTime() : def.value,
        input: payload.value,
        inclusive: def.inclusive,
        inst,
        continue: !def.abort
      });
    };
  });
  $ZodCheckGreaterThan = /* @__PURE__ */ $constructor("$ZodCheckGreaterThan", (inst, def) => {
    $ZodCheck.init(inst, def);
    const origin = numericOriginMap[typeof def.value];
    inst._zod.check = (payload) => {
      if (def.inclusive ? payload.value >= def.value : payload.value > def.value) {
        return;
      }
      payload.issues.push({
        origin: numericOriginMap[typeof payload.value] ?? origin,
        code: "too_small",
        minimum: typeof def.value === "object" ? def.value.getTime() : def.value,
        input: payload.value,
        inclusive: def.inclusive,
        inst,
        continue: !def.abort
      });
    };
  });
  $ZodCheckMultipleOf = /* @__PURE__ */ $constructor("$ZodCheckMultipleOf", (inst, def) => {
    $ZodCheck.init(inst, def);
    inst._zod.check = (payload) => {
      if (typeof payload.value !== typeof def.value)
        throw new Error("Cannot mix number and bigint in multiple_of check.");
      const isMultiple = typeof payload.value === "bigint" ? def.value !== BigInt(0) && payload.value % def.value === BigInt(0) : floatSafeRemainder(payload.value, def.value) === 0;
      if (isMultiple)
        return;
      payload.issues.push({
        origin: typeof payload.value,
        code: "not_multiple_of",
        divisor: def.value,
        input: payload.value,
        inst,
        continue: !def.abort
      });
    };
  });
  $ZodCheckNumberFormat = /* @__PURE__ */ $constructor("$ZodCheckNumberFormat", (inst, def) => {
    $ZodCheck.init(inst, def);
    def.format = def.format || "float64";
    const isInt = def.format?.includes("int");
    const origin = isInt ? "int" : "number";
    const [minimum, maximum] = NUMBER_FORMAT_RANGES[def.format];
    inst._zod.check = (payload) => {
      const input = payload.value;
      if (isInt) {
        if (!Number.isInteger(input)) {
          payload.issues.push({
            expected: origin,
            format: def.format,
            code: "invalid_type",
            continue: false,
            input,
            inst
          });
          return;
        }
        if (!Number.isSafeInteger(input)) {
          if (input > 0) {
            payload.issues.push({
              input,
              code: "too_big",
              maximum: Number.MAX_SAFE_INTEGER,
              note: "Integers must be within the safe integer range.",
              inst,
              origin,
              inclusive: true,
              continue: !def.abort
            });
          } else {
            payload.issues.push({
              input,
              code: "too_small",
              minimum: Number.MIN_SAFE_INTEGER,
              note: "Integers must be within the safe integer range.",
              inst,
              origin,
              inclusive: true,
              continue: !def.abort
            });
          }
          return;
        }
      }
      if (input < minimum) {
        payload.issues.push({
          origin: "number",
          input,
          code: "too_small",
          minimum,
          inclusive: true,
          inst,
          continue: !def.abort
        });
      }
      if (input > maximum) {
        payload.issues.push({
          origin: "number",
          input,
          code: "too_big",
          maximum,
          inclusive: true,
          inst,
          continue: !def.abort
        });
      }
    };
  });
  $ZodCheckMaxLength = /* @__PURE__ */ $constructor("$ZodCheckMaxLength", (inst, def) => {
    var _a;
    $ZodCheck.init(inst, def);
    (_a = inst._zod.def).when ?? (_a.when = _whenHasLength);
    inst._zod.check = (payload) => {
      const input = payload.value;
      const units = input.length;
      const length = typeof input === "string" && units > def.maximum ? codePointLength(input) : units;
      if (length <= def.maximum)
        return;
      const origin = getLengthableOrigin(input);
      payload.issues.push({
        origin,
        code: "too_big",
        maximum: def.maximum,
        inclusive: true,
        input,
        inst,
        continue: !def.abort
      });
    };
  });
  $ZodCheckMinLength = /* @__PURE__ */ $constructor("$ZodCheckMinLength", (inst, def) => {
    var _a;
    $ZodCheck.init(inst, def);
    (_a = inst._zod.def).when ?? (_a.when = _whenHasLength);
    inst._zod.check = (payload) => {
      const input = payload.value;
      const units = input.length;
      const length = typeof input === "string" && units >= def.minimum && units < def.minimum * 2 ? codePointLength(input) : units;
      if (length >= def.minimum)
        return;
      const origin = getLengthableOrigin(input);
      payload.issues.push({
        origin,
        code: "too_small",
        minimum: def.minimum,
        inclusive: true,
        input,
        inst,
        continue: !def.abort
      });
    };
  });
  $ZodCheckLengthEquals = /* @__PURE__ */ $constructor("$ZodCheckLengthEquals", (inst, def) => {
    var _a;
    $ZodCheck.init(inst, def);
    (_a = inst._zod.def).when ?? (_a.when = _whenHasLength);
    inst._zod.check = (payload) => {
      const input = payload.value;
      const units = input.length;
      const length = typeof input === "string" && units >= def.length && units <= def.length * 2 ? codePointLength(input) : units;
      if (length === def.length)
        return;
      const origin = getLengthableOrigin(input);
      const tooBig = length > def.length;
      payload.issues.push({
        origin,
        ...tooBig ? { code: "too_big", maximum: def.length } : { code: "too_small", minimum: def.length },
        inclusive: true,
        exact: true,
        input: payload.value,
        inst,
        continue: !def.abort
      });
    };
  });
  $ZodCheckStringFormat = /* @__PURE__ */ $constructor("$ZodCheckStringFormat", (inst, def) => {
    var _a, _b;
    $ZodCheck.init(inst, def);
    if (def.pattern)
      (_a = inst._zod).check ?? (_a.check = (payload) => {
        def.pattern.lastIndex = 0;
        if (def.pattern.test(payload.value))
          return;
        payload.issues.push({
          origin: "string",
          code: "invalid_format",
          format: def.format,
          input: payload.value,
          ...def.pattern ? { pattern: def.pattern.toString() } : {},
          inst,
          continue: !def.abort
        });
      });
    else
      (_b = inst._zod).check ?? (_b.check = () => {});
  });
  $ZodCheckRegex = /* @__PURE__ */ $constructor("$ZodCheckRegex", (inst, def) => {
    $ZodCheckStringFormat.init(inst, def);
    inst._zod.check = (payload) => {
      def.pattern.lastIndex = 0;
      if (def.pattern.test(payload.value))
        return;
      payload.issues.push({
        origin: "string",
        code: "invalid_format",
        format: "regex",
        input: payload.value,
        pattern: def.pattern.toString(),
        inst,
        continue: !def.abort
      });
    };
  });
  $ZodCheckLowerCase = /* @__PURE__ */ $constructor("$ZodCheckLowerCase", (inst, def) => {
    def.pattern ?? (def.pattern = lowercase);
    $ZodCheckStringFormat.init(inst, def);
  });
  $ZodCheckUpperCase = /* @__PURE__ */ $constructor("$ZodCheckUpperCase", (inst, def) => {
    def.pattern ?? (def.pattern = uppercase);
    $ZodCheckStringFormat.init(inst, def);
  });
  $ZodCheckIncludes = /* @__PURE__ */ $constructor("$ZodCheckIncludes", (inst, def) => {
    $ZodCheck.init(inst, def);
    const escapedRegex = escapeRegex(def.includes);
    const pattern = new RegExp(typeof def.position === "number" ? `^.{${def.position},}${escapedRegex}` : escapedRegex);
    def.pattern = pattern;
    inst._zod.check = (payload) => {
      if (payload.value.includes(def.includes, def.position))
        return;
      payload.issues.push({
        origin: "string",
        code: "invalid_format",
        format: "includes",
        includes: def.includes,
        input: payload.value,
        inst,
        continue: !def.abort
      });
    };
  });
  $ZodCheckStartsWith = /* @__PURE__ */ $constructor("$ZodCheckStartsWith", (inst, def) => {
    $ZodCheck.init(inst, def);
    const pattern = new RegExp(`^${escapeRegex(def.prefix)}.*`);
    def.pattern ?? (def.pattern = pattern);
    inst._zod.check = (payload) => {
      if (payload.value.startsWith(def.prefix))
        return;
      payload.issues.push({
        origin: "string",
        code: "invalid_format",
        format: "starts_with",
        prefix: def.prefix,
        input: payload.value,
        inst,
        continue: !def.abort
      });
    };
  });
  $ZodCheckEndsWith = /* @__PURE__ */ $constructor("$ZodCheckEndsWith", (inst, def) => {
    $ZodCheck.init(inst, def);
    const pattern = new RegExp(`.*${escapeRegex(def.suffix)}$`);
    def.pattern ?? (def.pattern = pattern);
    inst._zod.check = (payload) => {
      if (payload.value.endsWith(def.suffix))
        return;
      payload.issues.push({
        origin: "string",
        code: "invalid_format",
        format: "ends_with",
        suffix: def.suffix,
        input: payload.value,
        inst,
        continue: !def.abort
      });
    };
  });
  $ZodCheckOverwrite = /* @__PURE__ */ $constructor("$ZodCheckOverwrite", (inst, def) => {
    $ZodCheck.init(inst, def);
    inst._zod.check = (payload) => {
      payload.value = def.tx(payload.value);
    };
  });
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/core/doc.js
class Doc {
  constructor(args = [], closed = {}) {
    this.content = [];
    this.indent = 0;
    this.args = args;
    this.closed = closed;
  }
  indented(fn) {
    this.indent += 1;
    try {
      fn(this);
    } finally {
      this.indent -= 1;
    }
  }
  write(arg) {
    if (typeof arg === "function") {
      arg(this, { execution: "sync" });
      arg(this, { execution: "async" });
      return;
    }
    const content = arg;
    const lines = content.split(`
`).filter((x) => x);
    const minIndent = Math.min(...lines.map((x) => x.length - x.trimStart().length));
    const dedented = lines.map((x) => x.slice(minIndent)).map((x) => " ".repeat(this.indent * 2) + x);
    for (const line of dedented) {
      this.content.push(line);
    }
  }
  compile() {
    const F = Function;
    const content = this?.content ?? [``];
    const factory = new F(...Object.keys(this.closed), `return function (${this.args.join(", ")}) {
${content.join(`
`)}
};`);
    return factory(...Object.values(this.closed));
  }
}

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/core/versions.js
var version;
var init_versions = __esm(() => {
  version = {
    major: 4,
    minor: 6,
    patch: 7
  };
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/core/schemas.js
async function validateAsync2(inst, value) {
  const ctx = { async: true };
  return toStandardResult(await inst._zod.run({ value, issues: [] }, ctx), ctx);
}
function standardProps(inst) {
  return {
    validate: (value) => {
      const ctx = { async: false };
      try {
        const r = inst._zod.run({ value, issues: [] }, ctx);
        if (!(r instanceof Promise))
          return toStandardResult(r, ctx);
      } catch (_) {}
      return validateAsync2(inst, value);
    },
    vendor: "zod",
    version: 1
  };
}
function canParseURL(input) {
  try {
    if (typeof URL !== "undefined" && typeof URL.canParse === "function")
      return URL.canParse(input);
    new URL(input);
    return true;
  } catch {
    return false;
  }
}
function validateURL(trimmed, def) {
  if (!("normalize" in def) && !("hostname" in def) && !("protocol" in def)) {
    return canParseURL(trimmed) || URL_UNPARSEABLE;
  }
  return parseURLObject(trimmed, def);
}
function parseURLObject(trimmed, def) {
  if (!def.normalize && def.protocol?.source === httpProtocol.source && !/^https?:\/\//i.test(trimmed)) {
    return URL_BAD_FORMAT;
  }
  try {
    if (typeof URL !== "undefined") {
      const URLStatic = URL;
      if (typeof URLStatic.parse === "function")
        return URLStatic.parse(trimmed) ?? URL_UNPARSEABLE;
    }
    return new URL(trimmed);
  } catch {
    return URL_UNPARSEABLE;
  }
}
function stripTabAndNewline(value) {
  return value.replace(asciiTabOrNewline, "");
}
function urlHostnameOk(url, hostname) {
  hostname.lastIndex = 0;
  return hostname.test(url.hostname);
}
function urlProtocolOk(url, protocol) {
  protocol.lastIndex = 0;
  return protocol.test(url.protocol.endsWith(":") ? url.protocol.slice(0, -1) : url.protocol);
}
function isValidIPv6(value) {
  if (!ipv6Alphabet.test(value))
    return false;
  return canParseURL(`http://[${value}]`);
}
function isValidCIDRv6(value) {
  const parts = value.split("/");
  if (parts.length !== 2)
    return false;
  const [address, prefix] = parts;
  if (!prefix)
    return false;
  const prefixNum = Number(prefix);
  if (`${prefixNum}` !== prefix)
    return false;
  if (prefixNum < 0 || prefixNum > 128)
    return false;
  return isValidIPv6(address);
}
function isValidBase64(data) {
  if (data === "")
    return true;
  if (/\s/.test(data))
    return false;
  if (data.length % 4 !== 0)
    return false;
  try {
    atob(data);
    return true;
  } catch {
    return false;
  }
}
function isValidBase64URL(data) {
  if (!base64urlCharset.test(data))
    return false;
  const base64 = data.replace(/[-_]/g, (c) => c === "-" ? "+" : "/");
  const padded = base64.padEnd(Math.ceil(base64.length / 4) * 4, "=");
  return isValidBase64(padded);
}
function isValidJWT(token, algorithm = null) {
  try {
    const tokensParts = token.split(".");
    if (tokensParts.length !== 3)
      return false;
    const [header] = tokensParts;
    if (!header)
      return false;
    const parsedHeader = JSON.parse(atob(header));
    if ("typ" in parsedHeader && parsedHeader?.typ !== "JWT")
      return false;
    if (!parsedHeader.alg)
      return false;
    if (algorithm && (!("alg" in parsedHeader) || parsedHeader.alg !== algorithm))
      return false;
    return true;
  } catch {
    return false;
  }
}
function capSize(inst, size) {
  const caps = sizeCaps(inst._zod.def.checks);
  if (!caps.length)
    return;
  const cap = Math.min(...caps.map((c) => c[0]));
  const parse = inst._zod.parse;
  inst._zod.parse = (payload, ctx) => {
    const n = size(payload.value);
    if (n > cap && !ctx?.skipChecks && ctx?.direction !== "backward") {
      for (const [max, ch] of sizeCaps(inst._zod.def.checks)) {
        if (n > max && ch._zod.def.when(payload)) {
          const start = payload.issues.length;
          ch._zod.check(payload);
          payload.issues[start].continue = false;
          attachSchema(payload.issues, start, inst);
          return payload;
        }
      }
    }
    return parse(payload, ctx);
  };
}
function handleArrayResult(result, final, index) {
  if (result.issues.length) {
    final.issues.push(...prefixIssues(index, result.issues));
  }
  final.value[index] = result.value;
}
function handlePropertyResult(result, final, key, input, optin, optout) {
  const isPresent = key in input;
  const isOptionalOut = optout === "optional";
  if (!isPresent && isOptionalOut && optin === "optional") {
    return;
  }
  if (result.issues.length) {
    if (optin !== undefined && isOptionalOut && !isPresent) {
      return;
    }
    final.issues.push(...prefixIssues(key, result.issues));
  }
  if (!isPresent && optin === undefined) {
    if (!result.issues.length) {
      final.issues.push({
        code: "invalid_type",
        expected: "nonoptional",
        input: undefined,
        path: [key]
      });
    }
    return;
  }
  if (result.value === undefined) {
    if (isPresent || optin === "defaulted" && !isOptionalOut) {
      final.value[key] = undefined;
    }
  } else {
    final.value[key] = result.value;
  }
}
function normalizeDef(def) {
  const keys = Object.keys(def.shape);
  const ownSymbols = Object.getOwnPropertySymbols(def.shape);
  const symbolKeys = ownSymbols.length ? ownSymbols : NO_SYMBOL_KEYS;
  const allKeys = symbolKeys.length ? [...keys, ...symbolKeys] : keys;
  for (const k of allKeys) {
    if (!def.shape?.[k]?._zod?.traits?.has("$ZodType")) {
      throw new Error(`Invalid element at key "${String(k)}": expected a Zod schema`);
    }
  }
  const okeys = optionalKeys(def.shape);
  return {
    ...def,
    allKeys,
    symbolKeys,
    keySet: new Set(keys),
    numKeys: keys.length,
    optionalKeys: new Set(okeys)
  };
}
function handleCatchall(proms, input, payload, ctx, def, inst, abortEarly) {
  const unrecognized = [];
  const keySet = def.keySet;
  const _catchall = def.catchall._zod;
  const t = _catchall.def.type;
  const optin = _catchall.optin;
  const optout = _catchall.optout;
  let seen = 0;
  for (const key in input) {
    if (abortEarly && payload.issues.length !== seen) {
      if (aborted(payload, seen))
        break;
      seen = payload.issues.length;
    }
    if (keySet.has(key))
      continue;
    if (key === "__proto__") {
      if (t === "never")
        unrecognized.push(key);
      continue;
    }
    if (t === "never") {
      unrecognized.push(key);
      continue;
    }
    const r = _catchall.run({ value: input[key], issues: [] }, ctx);
    if (r instanceof Promise) {
      proms.push(r.then((r) => handlePropertyResult(r, payload, key, input, optin, optout)));
    } else {
      handlePropertyResult(r, payload, key, input, optin, optout);
    }
  }
  if (unrecognized.length) {
    payload.issues.push({
      code: "unrecognized_keys",
      keys: unrecognized,
      input,
      inst,
      continue: true
    });
  }
  if (!proms.length)
    return payload;
  return Promise.all(proms).then(() => {
    return payload;
  });
}
function handleUnionResults(results, final, inst, ctx) {
  for (const result of results) {
    if (result.issues.length === 0) {
      final.value = result.value;
      return final;
    }
  }
  const nonaborted = results.filter((r) => !aborted(r));
  if (nonaborted.length === 1) {
    final.value = nonaborted[0].value;
    return nonaborted[0];
  }
  final.issues.push({
    code: "invalid_union",
    input: final.value,
    inst,
    errors: results.map((result) => result.issues.map((iss) => finalizeIssue(iss, ctx, config())))
  });
  return final;
}
function mergeValues(a, b) {
  if (a === b) {
    return { valid: true, data: a };
  }
  if (a instanceof Date && b instanceof Date && +a === +b) {
    return { valid: true, data: a };
  }
  if (isPlainObject(a) && isPlainObject(b)) {
    const bKeys = Object.keys(b);
    const sharedKeys = Object.keys(a).filter((key) => bKeys.indexOf(key) !== -1);
    const newObj = { ...a, ...b };
    if (Object.prototype.hasOwnProperty.call(newObj, "__proto__"))
      delete newObj.__proto__;
    for (const key of sharedKeys) {
      if (key === "__proto__")
        continue;
      const sharedValue = mergeValues(a[key], b[key]);
      if (!sharedValue.valid) {
        return {
          valid: false,
          mergeErrorPath: [key, ...sharedValue.mergeErrorPath]
        };
      }
      newObj[key] = sharedValue.data;
    }
    return { valid: true, data: newObj };
  }
  if (Array.isArray(a) && Array.isArray(b)) {
    if (a.length !== b.length) {
      return { valid: false, mergeErrorPath: [] };
    }
    const newArray = [];
    for (let index = 0;index < a.length; index++) {
      const itemA = a[index];
      const itemB = b[index];
      const sharedValue = mergeValues(itemA, itemB);
      if (!sharedValue.valid) {
        return {
          valid: false,
          mergeErrorPath: [index, ...sharedValue.mergeErrorPath]
        };
      }
      newArray.push(sharedValue.data);
    }
    return { valid: true, data: newArray };
  }
  return { valid: false, mergeErrorPath: [] };
}
function handleIntersectionResults(result, left, right) {
  const unrecKeys = new Map;
  let unrecIssue;
  const keyIssues = new Map;
  const collect = (iss, side) => {
    let keys;
    if (iss.code === "unrecognized_keys" && !iss.path?.length) {
      unrecIssue ?? (unrecIssue = iss);
      keys = iss.keys;
    } else if (iss.code === "invalid_key" && iss.origin === "record" && iss.path?.length === 1) {
      const k = String(iss.path[0]);
      if (!keyIssues.has(k))
        keyIssues.set(k, iss);
      keys = [k];
    } else {
      return false;
    }
    for (const k of keys) {
      if (!unrecKeys.has(k))
        unrecKeys.set(k, {});
      unrecKeys.get(k)[side] = true;
    }
    return true;
  };
  for (const iss of left.issues) {
    if (!collect(iss, "l"))
      result.issues.push(iss);
  }
  for (const iss of right.issues) {
    if (!collect(iss, "r"))
      result.issues.push(iss);
  }
  const bothKeys = [...unrecKeys].filter(([, f]) => f.l && f.r).map(([k]) => k);
  if (bothKeys.length) {
    const aggregated = unrecIssue ? bothKeys.filter((k) => unrecIssue.keys.includes(k)) : [];
    if (aggregated.length)
      result.issues.push({ ...unrecIssue, keys: aggregated });
    for (const k of bothKeys) {
      if (!aggregated.includes(k) && keyIssues.has(k))
        result.issues.push(keyIssues.get(k));
    }
  }
  const merged = mergeValues(left.value, right.value);
  if (!merged.valid) {
    if (aborted(result))
      return result;
    throw new Error(`Unmergable intersection. Error path: ` + `${JSON.stringify(merged.mergeErrorPath)}`);
  }
  result.value = merged.data;
  return result;
}
function handleOptionalResult(payload, result) {
  payload.value = result.issues.length ? undefined : result.value;
  return payload;
}
function handleDefaultResult(payload, def) {
  if (payload.value === undefined) {
    payload.value = def.defaultValue;
  }
  return payload;
}
function handleNonOptionalResult(payload, inst) {
  if (!payload.issues.length && payload.value === undefined) {
    payload.issues.push({
      code: "invalid_type",
      expected: "nonoptional",
      input: payload.value,
      inst
    });
  }
  return payload;
}
function handleCatchResult(payload, result, def, ctx) {
  if (!result.issues.length) {
    payload.value = result.value;
    if (result.memo)
      payload.memo = true;
    return payload;
  }
  payload.value = def.catchValue({
    ...result,
    value: payload.value,
    error: {
      issues: result.issues.map((iss) => finalizeIssue(iss, ctx, config()))
    },
    input: payload.value
  });
  return payload;
}
function handlePipeResult(left, next, ctx) {
  if (left.issues.some((iss) => iss.code !== "unrecognized_keys")) {
    left.aborted = true;
    return left;
  }
  return next._zod.run({ value: left.value, issues: left.issues }, ctx);
}
function handleReadonlyResult(payload) {
  if (!payload.memo)
    payload.value = Object.freeze(payload.value);
  return payload;
}
function handleRefineResult(result, payload, input, inst) {
  if (!result) {
    const _iss = {
      code: "custom",
      input,
      inst,
      path: [...inst._zod.def.path ?? []],
      continue: !inst._zod.def.abort
    };
    if (inst._zod.def.params)
      _iss.params = inst._zod.def.params;
    payload.issues.push(issue(_iss));
  }
}
var $ZodType, toStandardResult = (r, ctx) => r.issues.length ? { issues: r.issues.map((iss) => finalizeIssue(iss, ctx, config())) } : { value: r.value }, $ZodString, $ZodStringFormat, $ZodGUID, $ZodUUID, $ZodEmail, URL_BAD_FORMAT = 1, URL_UNPARSEABLE = 2, asciiTabOrNewline, $ZodURL, $ZodEmoji, $ZodNanoID, $ZodCUID, $ZodCUID2, $ZodULID, $ZodXID, $ZodKSUID, $ZodISODateTime, $ZodISODate, $ZodISOTime, $ZodISODuration, $ZodIPv4, ipv6Alphabet, $ZodIPv6, $ZodCIDRv4, $ZodCIDRv6, base64Charset, $ZodBase64, base64urlCharset, $ZodBase64URL, $ZodE164, $ZodJWT, $ZodNumber, $ZodNumberFormat, $ZodBoolean, $ZodUnknown, $ZodNever, arraySize = (input) => Array.isArray(input) ? input.length : -1, $ZodArray, NO_SYMBOL_KEYS, $ZodObject, $ZodObjectJIT, $ZodUnion, $ZodIntersection, $ZodRecord, $ZodEnum, $ZodTransform, $ZodOptional, $ZodExactOptional, $ZodNullable, $ZodDefault, $ZodPrefault, $ZodNonOptional, $ZodCatch, $ZodPipe, $ZodReadonly, $ZodCustom;
var init_schemas = __esm(() => {
  init_checks();
  init_core();
  init_regexes();
  init_util();
  init_versions();
  init_util();
  $ZodType = /* @__PURE__ */ $constructor("$ZodType", (inst, def) => {
    var _a;
    inst ?? (inst = {});
    inst._zod.def = def;
    inst._zod.bag = inst._zod.bag || {};
    inst._zod.version = version;
    const defChecks = inst._zod.def.checks;
    const checks = inst._zod.traits.has("$ZodCheck") ? [inst, ...defChecks ?? []] : defChecks?.length ? [...defChecks] : [];
    for (const ch of checks) {
      for (const fn of ch._zod.onattach) {
        fn(inst);
      }
    }
    if (checks.length === 0) {
      (_a = inst._zod).deferred ?? (_a.deferred = []);
      inst._zod.deferred?.push(() => {
        inst._zod.run = inst._zod.parse;
      });
    } else {
      const runChecks = (payload, checks, ctx) => {
        if (payload.memo)
          return payload;
        let isAborted = aborted(payload);
        let asyncResult;
        for (const ch of checks) {
          if (ch._zod.def.when) {
            if (explicitlyAborted(payload))
              continue;
            const shouldRun = ch._zod.def.when(payload);
            if (!shouldRun)
              continue;
          } else if (isAborted) {
            continue;
          }
          const currLen = payload.issues.length;
          const _ = ch._zod.check(payload);
          if (_ instanceof Promise && ctx?.async === false) {
            throw new $ZodAsyncError;
          }
          if (asyncResult || _ instanceof Promise) {
            asyncResult = (asyncResult ?? Promise.resolve()).then(async () => {
              await _;
              const nextLen = payload.issues.length;
              if (nextLen === currLen)
                return;
              attachSchema(payload.issues, currLen, inst);
              if (!isAborted)
                isAborted = aborted(payload, currLen);
            });
          } else {
            const nextLen = payload.issues.length;
            if (nextLen === currLen)
              continue;
            attachSchema(payload.issues, currLen, inst);
            if (!isAborted)
              isAborted = aborted(payload, currLen);
          }
        }
        if (asyncResult) {
          return asyncResult.then(() => {
            return payload;
          });
        }
        return payload;
      };
      const handleCanaryResult = (canary, payload, ctx) => {
        if (aborted(canary)) {
          canary.aborted = true;
          return canary;
        }
        const checkResult = runChecks(payload, checks, ctx);
        if (checkResult instanceof Promise) {
          if (ctx.async === false)
            throw new $ZodAsyncError;
          return checkResult.then((checkResult) => inst._zod.parse(checkResult, ctx));
        }
        return inst._zod.parse(checkResult, ctx);
      };
      inst._zod.run = (payload, ctx) => {
        if (ctx.skipChecks) {
          return inst._zod.parse(payload, ctx);
        }
        if (ctx.direction === "backward") {
          const canary = inst._zod.parse({ value: payload.value, issues: [] }, { ...ctx, skipChecks: true });
          if (canary instanceof Promise) {
            return canary.then((canary) => {
              return handleCanaryResult(canary, payload, ctx);
            });
          }
          return handleCanaryResult(canary, payload, ctx);
        }
        const result = inst._zod.parse(payload, ctx);
        if (result instanceof Promise) {
          if (ctx.async === false)
            throw new $ZodAsyncError;
          return result.then((result) => runChecks(result, checks, ctx));
        }
        return runChecks(result, checks, ctx);
      };
    }
  }, {
    get "~standard"() {
      return hide(this, "~standard", standardProps(this));
    },
    set "~standard"(value) {
      own(this, "~standard", value);
    }
  });
  $ZodString = /* @__PURE__ */ $constructor("$ZodString", (inst, def) => {
    $ZodType.init(inst, def);
    inst._zod.pattern = def.pattern ?? anyString;
    inst._zod.parse = (payload, _) => {
      if (def.coerce)
        try {
          payload.value = String(payload.value);
        } catch (_) {}
      if (typeof payload.value === "string")
        return payload;
      payload.issues.push({
        expected: "string",
        code: "invalid_type",
        input: payload.value,
        inst
      });
      return payload;
    };
  });
  $ZodStringFormat = /* @__PURE__ */ $constructor("$ZodStringFormat", (inst, def) => {
    $ZodCheckStringFormat.init(inst, def);
    $ZodString.init(inst, def);
  });
  $ZodGUID = /* @__PURE__ */ $constructor("$ZodGUID", (inst, def) => {
    def.pattern ?? (def.pattern = guid);
    $ZodStringFormat.init(inst, def);
  });
  $ZodUUID = /* @__PURE__ */ $constructor("$ZodUUID", (inst, def) => {
    if (def.version) {
      const versionMap = {
        v1: 1,
        v2: 2,
        v3: 3,
        v4: 4,
        v5: 5,
        v6: 6,
        v7: 7,
        v8: 8
      };
      const v = versionMap[def.version];
      if (v === undefined)
        throw new Error(`Invalid UUID version: "${def.version}"`);
      def.pattern ?? (def.pattern = uuid(v));
    } else
      def.pattern ?? (def.pattern = uuid());
    $ZodStringFormat.init(inst, def);
  });
  $ZodEmail = /* @__PURE__ */ $constructor("$ZodEmail", (inst, def) => {
    def.pattern ?? (def.pattern = email);
    $ZodStringFormat.init(inst, def);
  });
  asciiTabOrNewline = /[\t\n\r]/g;
  $ZodURL = /* @__PURE__ */ $constructor("$ZodURL", (inst, def) => {
    $ZodStringFormat.init(inst, def);
    inst._zod.check = (payload) => {
      try {
        const trimmed = payload.value.trim();
        const url = validateURL(trimmed, def);
        if (url === URL_BAD_FORMAT) {
          payload.issues.push({
            code: "invalid_format",
            format: "url",
            note: "Invalid URL format",
            input: payload.value,
            inst,
            continue: !def.abort
          });
          return;
        }
        if (url === URL_UNPARSEABLE) {
          payload.issues.push({
            code: "invalid_format",
            format: "url",
            input: payload.value,
            inst,
            continue: !def.abort
          });
          return;
        }
        if (url === true) {
          payload.value = stripTabAndNewline(trimmed);
          return;
        }
        if (def.hostname && !urlHostnameOk(url, def.hostname)) {
          payload.issues.push({
            code: "invalid_format",
            format: "url",
            note: "Invalid hostname",
            pattern: def.hostname.source,
            input: payload.value,
            inst,
            continue: !def.abort
          });
        }
        if (def.protocol && !urlProtocolOk(url, def.protocol)) {
          payload.issues.push({
            code: "invalid_format",
            format: "url",
            note: "Invalid protocol",
            pattern: def.protocol.source,
            input: payload.value,
            inst,
            continue: !def.abort
          });
        }
        payload.value = def.normalize ? url.href : stripTabAndNewline(trimmed);
        return;
      } catch (_) {
        payload.issues.push({
          code: "invalid_format",
          format: "url",
          input: payload.value,
          inst,
          continue: !def.abort
        });
      }
    };
  });
  $ZodEmoji = /* @__PURE__ */ $constructor("$ZodEmoji", (inst, def) => {
    def.pattern ?? (def.pattern = emoji());
    $ZodStringFormat.init(inst, def);
  });
  $ZodNanoID = /* @__PURE__ */ $constructor("$ZodNanoID", (inst, def) => {
    if (def.length !== undefined && (!Number.isInteger(def.length) || def.length < 1))
      throw new Error(`Invalid nanoid length: ${def.length}`);
    def.pattern ?? (def.pattern = def.length === undefined ? nanoid : nanoidOfLength(def.length));
    $ZodStringFormat.init(inst, def);
  });
  $ZodCUID = /* @__PURE__ */ $constructor("$ZodCUID", (inst, def) => {
    def.pattern ?? (def.pattern = cuid);
    $ZodStringFormat.init(inst, def);
  });
  $ZodCUID2 = /* @__PURE__ */ $constructor("$ZodCUID2", (inst, def) => {
    def.pattern ?? (def.pattern = cuid2);
    $ZodStringFormat.init(inst, def);
  });
  $ZodULID = /* @__PURE__ */ $constructor("$ZodULID", (inst, def) => {
    def.pattern ?? (def.pattern = ulid);
    $ZodStringFormat.init(inst, def);
  });
  $ZodXID = /* @__PURE__ */ $constructor("$ZodXID", (inst, def) => {
    def.pattern ?? (def.pattern = xid);
    $ZodStringFormat.init(inst, def);
  });
  $ZodKSUID = /* @__PURE__ */ $constructor("$ZodKSUID", (inst, def) => {
    def.pattern ?? (def.pattern = ksuid);
    $ZodStringFormat.init(inst, def);
  });
  $ZodISODateTime = /* @__PURE__ */ $constructor("$ZodISODateTime", (inst, def) => {
    def.pattern ?? (def.pattern = datetime(def));
    $ZodStringFormat.init(inst, def);
  });
  $ZodISODate = /* @__PURE__ */ $constructor("$ZodISODate", (inst, def) => {
    def.pattern ?? (def.pattern = date);
    $ZodStringFormat.init(inst, def);
  });
  $ZodISOTime = /* @__PURE__ */ $constructor("$ZodISOTime", (inst, def) => {
    def.pattern ?? (def.pattern = time(def));
    $ZodStringFormat.init(inst, def);
  });
  $ZodISODuration = /* @__PURE__ */ $constructor("$ZodISODuration", (inst, def) => {
    def.pattern ?? (def.pattern = duration);
    $ZodStringFormat.init(inst, def);
  });
  $ZodIPv4 = /* @__PURE__ */ $constructor("$ZodIPv4", (inst, def) => {
    def.pattern ?? (def.pattern = ipv4);
    $ZodStringFormat.init(inst, def);
  });
  ipv6Alphabet = /^[0-9a-fA-F:.]+$/;
  $ZodIPv6 = /* @__PURE__ */ $constructor("$ZodIPv6", (inst, def) => {
    def.pattern ?? (def.pattern = ipv6);
    $ZodStringFormat.init(inst, def);
    inst._zod.check = (payload) => {
      if (!isValidIPv6(payload.value)) {
        payload.issues.push({
          code: "invalid_format",
          format: "ipv6",
          input: payload.value,
          inst,
          continue: !def.abort
        });
      }
    };
  });
  $ZodCIDRv4 = /* @__PURE__ */ $constructor("$ZodCIDRv4", (inst, def) => {
    def.pattern ?? (def.pattern = cidrv4);
    $ZodStringFormat.init(inst, def);
  });
  $ZodCIDRv6 = /* @__PURE__ */ $constructor("$ZodCIDRv6", (inst, def) => {
    def.pattern ?? (def.pattern = cidrv6);
    $ZodStringFormat.init(inst, def);
    inst._zod.check = (payload) => {
      if (!isValidCIDRv6(payload.value)) {
        payload.issues.push({
          code: "invalid_format",
          format: "cidrv6",
          input: payload.value,
          inst,
          continue: !def.abort
        });
      }
    };
  });
  base64Charset = /^[0-9a-zA-Z+/]*={0,2}$/;
  $ZodBase64 = /* @__PURE__ */ $constructor("$ZodBase64", (inst, def) => {
    def.pattern ?? (def.pattern = base64Charset);
    $ZodStringFormat.init(inst, def);
    inst._zod.check = (payload) => {
      if (isValidBase64(payload.value))
        return;
      payload.issues.push({
        code: "invalid_format",
        format: "base64",
        input: payload.value,
        inst,
        continue: !def.abort
      });
    };
  });
  base64urlCharset = /^[A-Za-z0-9_-]*$/;
  $ZodBase64URL = /* @__PURE__ */ $constructor("$ZodBase64URL", (inst, def) => {
    def.pattern ?? (def.pattern = base64urlCharset);
    $ZodStringFormat.init(inst, def);
    inst._zod.check = (payload) => {
      if (isValidBase64URL(payload.value))
        return;
      payload.issues.push({
        code: "invalid_format",
        format: "base64url",
        input: payload.value,
        inst,
        continue: !def.abort
      });
    };
  });
  $ZodE164 = /* @__PURE__ */ $constructor("$ZodE164", (inst, def) => {
    def.pattern ?? (def.pattern = e164);
    $ZodStringFormat.init(inst, def);
  });
  $ZodJWT = /* @__PURE__ */ $constructor("$ZodJWT", (inst, def) => {
    $ZodStringFormat.init(inst, def);
    inst._zod.check = (payload) => {
      if (isValidJWT(payload.value, def.alg))
        return;
      payload.issues.push({
        code: "invalid_format",
        format: "jwt",
        input: payload.value,
        inst,
        continue: !def.abort
      });
    };
  });
  $ZodNumber = /* @__PURE__ */ $constructor("$ZodNumber", (inst, def) => {
    $ZodType.init(inst, def);
    inst._zod.pattern = number;
    inst._zod.parse = (payload, _ctx) => {
      if (def.coerce)
        try {
          payload.value = Number(payload.value);
        } catch (_) {}
      const input = payload.value;
      if (typeof input === "number" && !Number.isNaN(input) && Number.isFinite(input)) {
        return payload;
      }
      const received = typeof input === "number" ? Number.isNaN(input) ? "NaN" : !Number.isFinite(input) ? String(input) : undefined : undefined;
      payload.issues.push({
        expected: "number",
        code: "invalid_type",
        input,
        inst,
        ...received ? { received } : {}
      });
      return payload;
    };
  });
  $ZodNumberFormat = /* @__PURE__ */ $constructor("$ZodNumberFormat", (inst, def) => {
    $ZodCheckNumberFormat.init(inst, def);
    $ZodNumber.init(inst, def);
  });
  $ZodBoolean = /* @__PURE__ */ $constructor("$ZodBoolean", (inst, def) => {
    $ZodType.init(inst, def);
    inst._zod.pattern = boolean;
    inst._zod.parse = (payload, _ctx) => {
      if (def.coerce)
        try {
          payload.value = Boolean(payload.value);
        } catch (_) {}
      const input = payload.value;
      if (typeof input === "boolean")
        return payload;
      payload.issues.push({
        expected: "boolean",
        code: "invalid_type",
        input,
        inst
      });
      return payload;
    };
  });
  $ZodUnknown = /* @__PURE__ */ $constructor("$ZodUnknown", (inst, def) => {
    $ZodType.init(inst, def);
    inst._zod.parse = (payload) => payload;
  });
  $ZodNever = /* @__PURE__ */ $constructor("$ZodNever", (inst, def) => {
    $ZodType.init(inst, def);
    inst._zod.parse = (payload, _ctx) => {
      payload.issues.push({
        expected: "never",
        code: "invalid_type",
        input: payload.value,
        inst
      });
      return payload;
    };
  });
  $ZodArray = /* @__PURE__ */ $constructor("$ZodArray", (inst, def) => {
    $ZodType.init(inst, def);
    const memo = globalConfig.memoizer;
    memo?.attach(inst);
    inst._zod.parse = (payload, ctx) => {
      const input = payload.value;
      if (!Array.isArray(input)) {
        payload.issues.push({
          expected: "array",
          code: "invalid_type",
          input,
          inst
        });
        return payload;
      }
      payload.value = memo ? memo.alloc(inst, payload, Array(input.length), ctx) : Array(input.length);
      const proms = [];
      const abortEarly = ctx?.abortEarly;
      for (let i = 0;i < input.length; i++) {
        const item = input[i];
        const result = def.element._zod.run({
          value: item,
          issues: []
        }, ctx);
        if (result instanceof Promise) {
          proms.push(result.then((result) => handleArrayResult(result, payload, i)));
        } else {
          handleArrayResult(result, payload, i);
          if (abortEarly && result.issues.length !== 0 && aborted(result))
            break;
        }
      }
      if (proms.length) {
        return Promise.all(proms).then(() => payload);
      }
      return payload;
    };
    capSize(inst, arraySize);
  });
  NO_SYMBOL_KEYS = [];
  $ZodObject = /* @__PURE__ */ $constructor("$ZodObject", (inst, def) => {
    $ZodType.init(inst, def);
    const desc = Object.getOwnPropertyDescriptor(def, "shape");
    const sh = desc?.get ? desc.get.raw : def.shape ?? {};
    if (sh) {
      const get = () => {
        const newSh = { ...sh };
        Object.defineProperty(def, "shape", { value: newSh });
        get.raw = newSh;
        return newSh;
      };
      get.raw = sh;
      Object.defineProperty(def, "shape", { get });
    }
    const _normalized = cached(() => normalizeDef(def));
    defineLazyInternal(inst, "propValues", (zod) => {
      const shape = zod.def.shape;
      const propValues = {};
      for (const key in shape) {
        const field = shape[key]._zod;
        if (field.values) {
          if (!Object.prototype.hasOwnProperty.call(propValues, key)) {
            assignProp(propValues, key, new Set);
          }
          for (const v of field.values)
            propValues[key].add(v);
          if (field.optin !== undefined)
            propValues[key].add(undefined);
        }
      }
      return propValues;
    });
    const isObject2 = isObject;
    const catchall = def.catchall;
    let value;
    const memo = globalConfig.memoizer;
    memo?.attach(inst);
    inst._zod.parse = (payload, ctx) => {
      value ?? (value = _normalized.value);
      const input = payload.value;
      if (!isObject2(input)) {
        payload.issues.push({
          expected: "object",
          code: "invalid_type",
          input,
          inst
        });
        return payload;
      }
      payload.value = memo ? memo.alloc(inst, payload, {}, ctx) : {};
      const proms = [];
      const shape = value.shape;
      const abortEarly = ctx?.abortEarly;
      let seen = payload.issues.length;
      for (const key of value.allKeys) {
        if (abortEarly && payload.issues.length !== seen) {
          if (aborted(payload, seen))
            break;
          seen = payload.issues.length;
        }
        if (key === "__proto__")
          continue;
        const el = shape[key];
        const optin = el._zod.optin;
        const optout = el._zod.optout;
        const r = el._zod.run({ value: input[key], issues: [] }, ctx);
        if (r instanceof Promise) {
          proms.push(r.then((r) => handlePropertyResult(r, payload, key, input, optin, optout)));
        } else {
          handlePropertyResult(r, payload, key, input, optin, optout);
        }
      }
      if (!catchall) {
        return proms.length ? Promise.all(proms).then(() => payload) : payload;
      }
      return handleCatchall(proms, input, payload, ctx, _normalized.value, inst, abortEarly === true);
    };
  });
  $ZodObjectJIT = /* @__PURE__ */ $constructor("$ZodObjectJIT", (inst, def) => {
    $ZodObject.init(inst, def);
    const superParse = inst._zod.parse;
    const _normalized = cached(() => normalizeDef(def));
    const memo = globalConfig.memoizer;
    const generateFastpass = (shape) => {
      const normalized = _normalized.value;
      const syms = normalized.symbolKeys;
      const doc = new Doc(["payload", "ctx"], { shape, inst, memo, syms });
      const parseStr = (k) => `shape[${k}]._zod.run({ value: input[${k}], issues: [] }, ctx)`;
      const prefixStr = (id, k) => `
          let ${id}_ab = false;
          for (let i = 0; i < ${id}.issues.length; i++) {
            const iss = ${id}.issues[i];
            iss.path = iss.path ? [${k}, ...iss.path] : [${k}];
            payload.issues.push(iss);
            if (iss.continue !== true) ${id}_ab = true;
          }
          if (${id}_ab && ctx && ctx.abortEarly) {
            payload.value = newResult;
            return payload;
          }`;
      doc.write(`const input = payload.value;`);
      const ids = Object.create(null);
      let counter = 0;
      for (const key of normalized.allKeys) {
        ids[key] = `key_${counter++}`;
      }
      doc.write(memo ? `const newResult = memo.alloc(inst, payload, {}, ctx);` : `const newResult = {};`);
      for (const key of normalized.allKeys) {
        if (key === "__proto__")
          continue;
        const id = ids[key];
        const k = typeof key === "symbol" ? `syms[${syms.indexOf(key)}]` : esc(key);
        const isPresent = `${k} in input`;
        const schema = shape[key];
        const optin = schema?._zod?.optin;
        const isOptionalIn = optin !== undefined;
        const isOptionalOut = schema?._zod?.optout === "optional";
        doc.write(`const ${id} = ${parseStr(k)};`);
        if (isOptionalIn && isOptionalOut) {
          const assign = optin === "optional" ? `${id}_present` : `${id}.value !== undefined || ${id}_present`;
          doc.write(`
        const ${id}_present = ${isPresent};
        if (!${id}.issues.length || ${id}_present) {
          if (${id}.issues.length) {${prefixStr(id, k)}
          }

          if (${assign}) {
            newResult[${k}] = ${id}.value;
          }
        }

      `);
        } else if (!isOptionalIn) {
          doc.write(`
        const ${id}_present = ${isPresent};
        if (${id}.issues.length) {${prefixStr(id, k)}
        }
        if (!${id}_present && !${id}.issues.length) {
          payload.issues.push({
            code: "invalid_type",
            expected: "nonoptional",
            input: undefined,
            path: [${k}]
          });
          if (ctx && ctx.abortEarly) {
            payload.value = newResult;
            return payload;
          }
        }

        if (${id}_present) {
          newResult[${k}] = ${id}.value;
        }

      `);
        } else {
          doc.write(`
        if (${id}.issues.length) {${prefixStr(id, k)}
        }
      `);
          if (optin === "defaulted") {
            doc.write(`newResult[${k}] = ${id}.value;`);
          } else {
            doc.write(`
        if (${id}.value !== undefined || ${isPresent}) {
          newResult[${k}] = ${id}.value;
        }
      `);
          }
        }
      }
      doc.write(`payload.value = newResult;`);
      doc.write(`return payload;`);
      return doc.compile();
    };
    let fastpass;
    const isObject2 = isObject;
    const jit = !globalConfig.jitless;
    const allowsEval2 = allowsEval;
    const fastEnabled = jit && allowsEval2.value;
    const catchall = def.catchall;
    let value;
    inst._zod.parse = (payload, ctx) => {
      value ?? (value = _normalized.value);
      const input = payload.value;
      if (!isObject2(input)) {
        payload.issues.push({
          expected: "object",
          code: "invalid_type",
          input,
          inst
        });
        return payload;
      }
      if (jit && fastEnabled && ctx?.async === false && ctx.jitless !== true) {
        if (!fastpass)
          fastpass = generateFastpass(def.shape);
        payload = fastpass(payload, ctx);
        if (!catchall)
          return payload;
        return handleCatchall([], input, payload, ctx, value, inst, ctx?.abortEarly === true);
      }
      return superParse(payload, ctx);
    };
  });
  $ZodUnion = /* @__PURE__ */ $constructor("$ZodUnion", (inst, def) => {
    $ZodType.init(inst, def);
    defineLazyInternal(inst, "optin", (zod) => zod.def.options.some((o) => o._zod.optin === "defaulted") ? "defaulted" : zod.def.options.some((o) => o._zod.optin !== undefined) ? "optional" : undefined);
    defineLazyInternal(inst, "optout", (zod) => zod.def.options.some((o) => o._zod.optout === "optional") ? "optional" : undefined);
    defineLazyInternal(inst, "values", (zod) => {
      if (zod.def.options.every((o) => o._zod.values)) {
        return new Set(zod.def.options.flatMap((option) => Array.from(option._zod.values)));
      }
      return;
    });
    defineLazyInternal(inst, "pattern", (zod) => {
      if (zod.def.options.every((o) => o._zod.pattern)) {
        const patterns = zod.def.options.map((o) => o._zod.pattern);
        return new RegExp(`^(${patterns.map((p) => cleanRegex(p.source)).join("|")})$`);
      }
      return;
    });
    const first = def.options.length === 1 ? def.options[0]._zod.run : null;
    inst._zod.parse = (payload, ctx) => {
      if (first) {
        return first(payload, ctx);
      }
      let async = false;
      const results = [];
      for (const option of def.options) {
        const result = option._zod.run({
          value: payload.value,
          issues: []
        }, ctx);
        if (result instanceof Promise) {
          results.push(result);
          async = true;
        } else {
          if (result.issues.length === 0)
            return result;
          results.push(result);
        }
      }
      if (!async)
        return handleUnionResults(results, payload, inst, ctx);
      return Promise.all(results).then((results) => {
        return handleUnionResults(results, payload, inst, ctx);
      });
    };
  });
  $ZodIntersection = /* @__PURE__ */ $constructor("$ZodIntersection", (inst, def) => {
    $ZodType.init(inst, def);
    inst._zod.parse = (payload, ctx) => {
      const input = payload.value;
      const left = def.left._zod.run({ value: input, issues: [] }, ctx);
      const right = def.right._zod.run({ value: input, issues: [] }, ctx);
      const async = left instanceof Promise || right instanceof Promise;
      if (async) {
        return Promise.all([left, right]).then(([left, right]) => {
          return handleIntersectionResults(payload, left, right);
        });
      }
      return handleIntersectionResults(payload, left, right);
    };
  });
  $ZodRecord = /* @__PURE__ */ $constructor("$ZodRecord", (inst, def) => {
    $ZodType.init(inst, def);
    const memo = globalConfig.memoizer;
    memo?.attach(inst);
    inst._zod.parse = (payload, ctx) => {
      const input = payload.value;
      if (!isPlainObject(input)) {
        payload.issues.push({
          expected: "record",
          code: "invalid_type",
          input,
          inst
        });
        return payload;
      }
      const proms = [];
      const values = def.keyType._zod.values;
      if (values && !def.partial) {
        payload.value = memo ? memo.alloc(inst, payload, {}, ctx) : {};
        const recordKeys = new Set;
        for (const key of values) {
          if (typeof key === "string" || typeof key === "number" || typeof key === "symbol") {
            recordKeys.add(typeof key === "number" ? key.toString() : key);
            if (key === "__proto__")
              continue;
            const keyResult = def.keyType._zod.run({ value: key, issues: [] }, ctx);
            if (keyResult instanceof Promise) {
              throw new Error("Async schemas not supported in object keys currently");
            }
            if (keyResult.issues.length) {
              payload.issues.push({
                code: "invalid_key",
                origin: "record",
                issues: keyResult.issues.map((iss) => finalizeIssue(iss, ctx, config())),
                input: key,
                path: [key],
                inst
              });
              continue;
            }
            const outKey = keyResult.value;
            if (outKey === "__proto__")
              continue;
            const result = def.valueType._zod.run({ value: input[key], issues: [] }, ctx);
            if (result instanceof Promise) {
              proms.push(result.then((result) => {
                if (result.issues.length) {
                  payload.issues.push(...prefixIssues(key, result.issues));
                }
                payload.value[outKey] = result.value;
              }));
            } else {
              if (result.issues.length) {
                payload.issues.push(...prefixIssues(key, result.issues));
              }
              payload.value[outKey] = result.value;
            }
          }
        }
        let unrecognized;
        for (const key in input) {
          if (!recordKeys.has(key)) {
            if (def.mode === "loose") {
              if (key === "__proto__")
                continue;
              payload.value[key] = input[key];
            } else {
              unrecognized = unrecognized ?? [];
              unrecognized.push(key);
            }
          }
        }
        if (unrecognized && unrecognized.length > 0) {
          payload.issues.push({
            code: "unrecognized_keys",
            input,
            inst,
            keys: unrecognized,
            continue: true
          });
        }
      } else {
        payload.value = memo ? memo.alloc(inst, payload, {}, ctx) : {};
        let unrecognized;
        for (const key of Reflect.ownKeys(input)) {
          if (key === "__proto__")
            continue;
          if (!Object.prototype.propertyIsEnumerable.call(input, key))
            continue;
          let keyResult = def.keyType._zod.run({ value: key, issues: [] }, ctx);
          if (keyResult instanceof Promise) {
            throw new Error("Async schemas not supported in object keys currently");
          }
          const checkNumericKey = typeof key === "string" && number.test(key) && keyResult.issues.length;
          if (checkNumericKey) {
            const retryResult = def.keyType._zod.run({ value: Number(key), issues: [] }, ctx);
            if (retryResult instanceof Promise) {
              throw new Error("Async schemas not supported in object keys currently");
            }
            if (retryResult.issues.length === 0) {
              keyResult = retryResult;
            }
          }
          if (keyResult.issues.length) {
            if (def.mode === "loose") {
              payload.value[key] = input[key];
            } else if (values) {
              unrecognized = unrecognized ?? [];
              unrecognized.push(key);
            } else {
              payload.issues.push({
                code: "invalid_key",
                origin: "record",
                issues: keyResult.issues.map((iss) => finalizeIssue(iss, ctx, config())),
                input: key,
                path: [key],
                inst
              });
            }
            continue;
          }
          const outKey = keyResult.value;
          if (outKey === "__proto__")
            continue;
          const result = def.valueType._zod.run({ value: input[key], issues: [] }, ctx);
          if (result instanceof Promise) {
            proms.push(result.then((result) => {
              if (result.issues.length) {
                payload.issues.push(...prefixIssues(key, result.issues));
              }
              payload.value[outKey] = result.value;
            }));
          } else {
            if (result.issues.length) {
              payload.issues.push(...prefixIssues(key, result.issues));
            }
            payload.value[outKey] = result.value;
          }
        }
        if (unrecognized && unrecognized.length > 0) {
          payload.issues.push({
            code: "unrecognized_keys",
            input,
            inst,
            keys: unrecognized,
            continue: true
          });
        }
      }
      if (proms.length) {
        return Promise.all(proms).then(() => payload);
      }
      return payload;
    };
  });
  $ZodEnum = /* @__PURE__ */ $constructor("$ZodEnum", (inst, def) => {
    $ZodType.init(inst, def);
    const values = getEnumValues(def.entries);
    const valuesSet = new Set(values);
    inst._zod.values = valuesSet;
    defineLazyInternal(inst, "pattern", (zod) => {
      const patternValues = getEnumValues(zod.def.entries).filter((k) => propertyKeyTypes.has(typeof k));
      return new RegExp(patternValues.length ? `^(${patternValues.map((o) => escapeRegex(o.toString())).join("|")})$` : "^[^\\s\\S]$");
    });
    inst._zod.parse = (payload, _ctx) => {
      const input = payload.value;
      if (valuesSet.has(input)) {
        return payload;
      }
      payload.issues.push({
        code: "invalid_value",
        values,
        input,
        inst
      });
      return payload;
    };
  });
  $ZodTransform = /* @__PURE__ */ $constructor("$ZodTransform", (inst, def) => {
    $ZodType.init(inst, def);
    inst._zod.optin = "optional";
    globalConfig.memoizer?.guard(inst);
    inst._zod.parse = (payload, ctx) => {
      if (ctx.direction === "backward") {
        throw new $ZodEncodeError(inst.constructor.name);
      }
      const _out = def.transform(payload.value, payload);
      if (ctx.async) {
        const output = _out instanceof Promise ? _out : Promise.resolve(_out);
        return output.then((output) => {
          payload.value = output;
          return payload;
        });
      }
      if (_out instanceof Promise) {
        throw new $ZodAsyncError;
      }
      payload.value = _out;
      return payload;
    };
  });
  $ZodOptional = /* @__PURE__ */ $constructor("$ZodOptional", (inst, def) => {
    $ZodType.init(inst, def);
    defineLazyInternal(inst, "optin", (zod) => zod.def.innerType._zod.optin === "defaulted" ? "defaulted" : "optional");
    inst._zod.optout = "optional";
    defineLazyInternal(inst, "values", (zod) => {
      const values = zod.def.innerType._zod.values;
      return values ? new Set([...values, undefined]) : undefined;
    });
    defineLazyInternal(inst, "pattern", (zod) => {
      const pattern = zod.def.innerType._zod.pattern;
      return pattern ? new RegExp(`^(${cleanRegex(pattern.source)})?$`) : undefined;
    });
    inst._zod.parse = (payload, ctx) => {
      if (payload.value === undefined) {
        if (def.innerType._zod.optin !== "defaulted")
          return payload;
        const result = def.innerType._zod.run({ value: payload.value, issues: [] }, ctx);
        if (result instanceof Promise)
          return result.then((result) => handleOptionalResult(payload, result));
        return handleOptionalResult(payload, result);
      }
      return def.innerType._zod.run(payload, ctx);
    };
  });
  $ZodExactOptional = /* @__PURE__ */ $constructor("$ZodExactOptional", (inst, def) => {
    $ZodOptional.init(inst, def);
    defineLazyInternal(inst, "values", (zod) => zod.def.innerType._zod.values);
    defineLazyInternal(inst, "pattern", (zod) => zod.def.innerType._zod.pattern);
    inst._zod.parse = (payload, ctx) => {
      return def.innerType._zod.run(payload, ctx);
    };
  });
  $ZodNullable = /* @__PURE__ */ $constructor("$ZodNullable", (inst, def) => {
    $ZodType.init(inst, def);
    defineLazyInternal(inst, "optin", (zod) => zod.def.innerType._zod.optin);
    defineLazyInternal(inst, "optout", (zod) => zod.def.innerType._zod.optout);
    defineLazyInternal(inst, "pattern", (zod) => {
      const pattern = zod.def.innerType._zod.pattern;
      return pattern ? new RegExp(`^(${cleanRegex(pattern.source)}|null)$`) : undefined;
    });
    defineLazyInternal(inst, "values", (zod) => {
      return zod.def.innerType._zod.values ? new Set([...zod.def.innerType._zod.values, null]) : undefined;
    });
    inst._zod.parse = (payload, ctx) => {
      if (payload.value === null)
        return payload;
      return def.innerType._zod.run(payload, ctx);
    };
  });
  $ZodDefault = /* @__PURE__ */ $constructor("$ZodDefault", (inst, def) => {
    $ZodType.init(inst, def);
    inst._zod.optin = "defaulted";
    defineLazyInternal(inst, "values", (zod) => zod.def.innerType._zod.values);
    inst._zod.parse = (payload, ctx) => {
      if (ctx.direction === "backward") {
        return def.innerType._zod.run(payload, ctx);
      }
      if (payload.value === undefined) {
        payload.value = def.defaultValue;
        return payload;
      }
      const result = def.innerType._zod.run(payload, ctx);
      if (result instanceof Promise) {
        return result.then((result) => handleDefaultResult(result, def));
      }
      return handleDefaultResult(result, def);
    };
  });
  $ZodPrefault = /* @__PURE__ */ $constructor("$ZodPrefault", (inst, def) => {
    $ZodType.init(inst, def);
    inst._zod.optin = "defaulted";
    defineLazyInternal(inst, "values", (zod) => zod.def.innerType._zod.values);
    inst._zod.parse = (payload, ctx) => {
      if (ctx.direction === "backward") {
        return def.innerType._zod.run(payload, ctx);
      }
      if (payload.value === undefined) {
        payload.value = def.defaultValue;
      }
      return def.innerType._zod.run(payload, ctx);
    };
  });
  $ZodNonOptional = /* @__PURE__ */ $constructor("$ZodNonOptional", (inst, def) => {
    $ZodType.init(inst, def);
    defineLazyInternal(inst, "values", (zod) => {
      const v = zod.def.innerType._zod.values;
      return v ? new Set([...v].filter((x) => x !== undefined)) : undefined;
    });
    inst._zod.parse = (payload, ctx) => {
      const result = def.innerType._zod.run(payload, ctx);
      if (result instanceof Promise) {
        return result.then((result) => handleNonOptionalResult(result, inst));
      }
      return handleNonOptionalResult(result, inst);
    };
  });
  $ZodCatch = /* @__PURE__ */ $constructor("$ZodCatch", (inst, def) => {
    $ZodType.init(inst, def);
    defineLazyInternal(inst, "optin", (zod) => zod.def.innerType._zod.optin === "defaulted" ? "defaulted" : "optional");
    defineLazyInternal(inst, "optout", (zod) => zod.def.innerType._zod.optout);
    defineLazyInternal(inst, "values", (zod) => zod.def.innerType._zod.values);
    inst._zod.parse = (payload, ctx) => {
      if (ctx.direction === "backward") {
        return def.innerType._zod.run(payload, ctx);
      }
      const result = def.innerType._zod.run({ value: payload.value, issues: [] }, ctx);
      if (result instanceof Promise) {
        return result.then((result) => handleCatchResult(payload, result, def, ctx));
      }
      return handleCatchResult(payload, result, def, ctx);
    };
  });
  $ZodPipe = /* @__PURE__ */ $constructor("$ZodPipe", (inst, def) => {
    $ZodType.init(inst, def);
    defineLazyInternal(inst, "values", (zod) => zod.def.in._zod.values);
    defineLazyInternal(inst, "optin", (zod) => zod.def.in._zod.optin);
    defineLazyInternal(inst, "optout", (zod) => zod.def.out._zod.optout);
    defineLazyInternal(inst, "propValues", (zod) => zod.def.in._zod.propValues);
    inst._zod.parse = (payload, ctx) => {
      if (ctx.direction === "backward") {
        const right = def.out._zod.run(payload, ctx);
        if (right instanceof Promise) {
          return right.then((right) => handlePipeResult(right, def.in, ctx));
        }
        return handlePipeResult(right, def.in, ctx);
      }
      const left = def.in._zod.run(payload, ctx);
      if (left instanceof Promise) {
        return left.then((left) => handlePipeResult(left, def.out, ctx));
      }
      return handlePipeResult(left, def.out, ctx);
    };
  });
  $ZodReadonly = /* @__PURE__ */ $constructor("$ZodReadonly", (inst, def) => {
    $ZodType.init(inst, def);
    defineLazyInternal(inst, "propValues", (zod) => zod.def.innerType._zod.propValues);
    defineLazyInternal(inst, "values", (zod) => zod.def.innerType._zod.values);
    defineLazyInternal(inst, "optin", (zod) => zod.def.innerType?._zod?.optin);
    defineLazyInternal(inst, "optout", (zod) => zod.def.innerType?._zod?.optout);
    inst._zod.parse = (payload, ctx) => {
      if (ctx.direction === "backward") {
        return def.innerType._zod.run(payload, ctx);
      }
      const result = def.innerType._zod.run(payload, ctx);
      if (result instanceof Promise) {
        return result.then(handleReadonlyResult);
      }
      return handleReadonlyResult(result);
    };
  });
  $ZodCustom = /* @__PURE__ */ $constructor("$ZodCustom", (inst, def) => {
    $ZodCheck.init(inst, def);
    $ZodType.init(inst, def);
    inst._zod.parse = (payload, _) => {
      return payload;
    };
    inst._zod.check = (payload) => {
      const input = payload.value;
      const r = def.fn(input);
      if (r instanceof Promise) {
        return r.then((r) => handleRefineResult(r, payload, input, inst));
      }
      handleRefineResult(r, payload, input, inst);
      return;
    };
  });
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/core/memoizer.js
function isRef(value) {
  return value !== null && typeof value === "object";
}
function cloneIssues(issues) {
  return issues.map((iss) => iss.path ? { ...iss, path: iss.path.slice() } : { ...iss });
}
function isRecursive(inst, stack, resolve) {
  const cached = recursive.get(inst);
  if (cached !== undefined)
    return cached ? PROVEN : NONE;
  if (stack.has(inst))
    return PROVEN;
  stack.add(inst);
  let result = NONE;
  const check = (child) => {
    if (result !== PROVEN && child?._zod) {
      const answer = isRecursive(child, stack, resolve);
      if (answer > result)
        result = answer;
    }
  };
  const shape = (sh, spread) => {
    let answer = NONE;
    for (const key of Reflect.ownKeys(sh)) {
      const desc = Object.getOwnPropertyDescriptor(sh, key);
      if (spread && !desc.enumerable)
        continue;
      const child = desc.get ? ASSUMED : desc.value?._zod ? isRecursive(desc.value, stack, resolve) : NONE;
      if (child > answer)
        answer = child;
    }
    return answer;
  };
  const merge = (answer) => {
    if (answer > result)
      result = answer;
  };
  const def = inst._zod.def;
  const kind = def.type;
  switch (kind) {
    case "object": {
      const raw = rawShape(def);
      merge(raw ? shape(raw, true) : ASSUMED);
      check(def.catchall);
      break;
    }
    case "array":
      check(def.element);
      break;
    case "tuple":
      for (const el of def.items)
        check(el);
      check(def.rest);
      break;
    case "record":
    case "map":
      check(def.keyType);
      check(def.valueType);
      break;
    case "set":
      check(def.valueType);
      break;
    case "union":
      for (const el of def.options)
        check(el);
      break;
    case "intersection":
      check(def.left);
      check(def.right);
      break;
    case "optional":
    case "nullable":
    case "default":
    case "prefault":
    case "catch":
    case "readonly":
    case "nonoptional":
    case "promise":
    case "success":
      check(def.innerType);
      break;
    case "pipe":
      check(def.in);
      check(def.out);
      break;
    case "function":
      check(def.input);
      check(def.output);
      break;
    case "lazy": {
      const inner = def._cachedInner ?? (resolve ? inst._zod.innerType : undefined);
      merge(inner ? isRecursive(inner, stack, false) : ASSUMED);
      break;
    }
    case "template_literal":
    case "string":
    case "number":
    case "int":
    case "boolean":
    case "bigint":
    case "symbol":
    case "undefined":
    case "null":
    case "void":
    case "never":
    case "any":
    case "unknown":
    case "date":
    case "nan":
    case "enum":
    case "literal":
    case "file":
    case "transform":
    case "custom":
      break;
    default: {
      for (const key in def) {
        const desc = Object.getOwnPropertyDescriptor(def, key);
        if (!desc || desc.get)
          continue;
        const value = desc.value;
        if (!value || typeof value !== "object")
          continue;
        if (value._zod)
          check(value);
        else if (Array.isArray(value))
          for (const el of value)
            check(el);
      }
    }
  }
  stack.delete(inst);
  return settle(inst, result);
}
function settle(inst, answer) {
  if (answer !== ASSUMED)
    recursive.set(inst, answer === PROVEN);
  return answer;
}
function bucketFor(state, inst) {
  let bucket = state.buckets.get(inst);
  if (!bucket) {
    bucket = new WeakMap;
    state.buckets.set(inst, bucket);
  }
  return bucket;
}
function memoizer() {
  return memo;
}
function isBackEdge(ctx, value) {
  const backEdges = ctx[STATE]?.backEdges;
  return backEdges !== undefined && isRef(value) && backEdges.has(value);
}
var $ZodCyclicError, STATE = "~memo", NO_ISSUES, recursive, NONE = 0, ASSUMED = 1, PROVEN = 2, handoff, open, memo;
var init_memoizer = __esm(() => {
  init_util();
  $ZodCyclicError = class $ZodCyclicError extends Error {
    constructor() {
      super(`Cannot parse a reference cycle that closes through a transform`);
      this.name = "ZodCyclicError";
    }
  };
  NO_ISSUES = [];
  recursive = /* @__PURE__ */ new WeakMap;
  open = [];
  memo = {
    alloc(_inst, payload, empty) {
      const bucket = handoff;
      if (!bucket)
        return empty;
      handoff = undefined;
      const entry = { value: empty, issues: null };
      bucket.set(payload.value, entry);
      open.push(entry);
      return empty;
    },
    guard(inst) {
      var _a;
      (_a = inst._zod).deferred ?? (_a.deferred = []);
      inst._zod.deferred.push(() => {
        const base = inst._zod.parse;
        const wrapped = (payload, ctx) => {
          if (ctx.direction !== "backward" && isBackEdge(ctx, payload.value))
            throw new $ZodCyclicError;
          return base(payload, ctx);
        };
        inst._zod.parse = wrapped;
        if (inst._zod.run === base)
          inst._zod.run = wrapped;
      });
    },
    attach(inst) {
      var _a;
      let isRecursiveInst;
      let rechecked = false;
      let lastCtx;
      let lastBucket;
      (_a = inst._zod).deferred ?? (_a.deferred = []);
      inst._zod.deferred.push(() => {
        const base = inst._zod.parse;
        const wrapped = (payload, ctx) => {
          if (isRecursiveInst === undefined) {
            const walked = isRecursive(inst, new Set, false);
            if (walked === NONE) {
              inst._zod.parse = base;
              if (inst._zod.run === wrapped)
                inst._zod.run = base;
              return base(payload, ctx);
            }
            if (walked === PROVEN || rechecked)
              isRecursiveInst = true;
            else
              rechecked = true;
          }
          const input = payload.value;
          if (!isRef(input))
            return base(payload, ctx);
          let state = ctx[STATE];
          if (!state) {
            state = { buckets: new WeakMap, backEdges: undefined };
            ctx[STATE] = state;
          }
          let bucket;
          if (lastCtx === ctx) {
            bucket = lastBucket;
          } else {
            bucket = bucketFor(state, inst);
            lastCtx = ctx;
            lastBucket = bucket;
          }
          const hit = bucket.get(input);
          if (hit) {
            payload.value = hit.value;
            if (hit.issues) {
              if (hit.issues.length)
                payload.issues.push(...cloneIssues(hit.issues));
            } else {
              payload.memo = true;
              state.backEdges ?? (state.backEdges = new WeakSet);
              state.backEdges.add(hit.value);
            }
            return payload;
          }
          handoff = bucket;
          const depth = open.length;
          const result = base(payload, ctx);
          handoff = undefined;
          const entry = open.length > depth ? open.pop() : undefined;
          if (result instanceof Promise) {
            return result.then((r) => {
              if (entry)
                entry.issues = r.issues.length ? cloneIssues(r.issues) : NO_ISSUES;
              return r;
            });
          }
          if (entry)
            entry.issues = result.issues.length ? cloneIssues(result.issues) : NO_ISSUES;
          return result;
        };
        inst._zod.parse = wrapped;
        if (inst._zod.run === base)
          inst._zod.run = wrapped;
      });
    }
  };
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/locales/en.js
function en_default() {
  return {
    localeError: error()
  };
}
var error = () => {
  const Sizable = {
    string: { unit: "characters", verb: "to have" },
    file: { unit: "bytes", verb: "to have" },
    array: { unit: "items", verb: "to have" },
    set: { unit: "items", verb: "to have" },
    map: { unit: "entries", verb: "to have" }
  };
  function getSizing(origin) {
    return Sizable[origin] ?? null;
  }
  const FormatDictionary = {
    regex: "input",
    email: "email address",
    url: "URL",
    emoji: "emoji",
    uuid: "UUID",
    uuidv4: "UUIDv4",
    uuidv6: "UUIDv6",
    nanoid: "nanoid",
    guid: "GUID",
    cuid: "cuid",
    cuid2: "cuid2",
    ulid: "ULID",
    xid: "XID",
    ksuid: "KSUID",
    datetime: "ISO datetime",
    date: "ISO date",
    time: "ISO time",
    duration: "ISO duration",
    ipv4: "IPv4 address",
    ipv6: "IPv6 address",
    mac: "MAC address",
    cidrv4: "IPv4 range",
    cidrv6: "IPv6 range",
    base64: "base64-encoded string",
    base64url: "base64url-encoded string",
    json_string: "JSON string",
    e164: "E.164 number",
    currency_code: "currency code",
    credit_card: "credit card number",
    iban: "IBAN",
    jwt: "JWT",
    template_literal: "input"
  };
  const TypeDictionary = {
    nan: "NaN"
  };
  function getTypeName(type, input) {
    if (type === "number" && typeof input === "number" && !Number.isFinite(input)) {
      return String(input);
    }
    return TypeDictionary[type] ?? type;
  }
  return (issue) => {
    switch (issue.code) {
      case "invalid_type": {
        const expected = getTypeName(issue.expected);
        const receivedType = parsedType(issue.input);
        const received = getTypeName(receivedType, issue.input);
        return `Invalid input: expected ${expected}, received ${received}`;
      }
      case "invalid_value":
        if (issue.values.length === 1)
          return `Invalid input: expected ${stringifyPrimitive(issue.values[0])}`;
        return `Invalid option: expected one of ${joinValues(issue.values, "|")}`;
      case "too_big": {
        const adj = issue.exact ? "exactly " : issue.inclusive ? "<=" : "<";
        const sizing = getSizing(issue.origin);
        if (sizing)
          return `Too big: expected ${issue.origin ?? "value"} to have ${adj}${issue.maximum.toString()} ${sizing.unit ?? "elements"}`;
        return `Too big: expected ${issue.origin ?? "value"} to be ${adj}${issue.maximum.toString()}`;
      }
      case "too_small": {
        const adj = issue.exact ? "exactly " : issue.inclusive ? ">=" : ">";
        const sizing = getSizing(issue.origin);
        if (sizing) {
          return `Too small: expected ${issue.origin} to have ${adj}${issue.minimum.toString()} ${sizing.unit}`;
        }
        return `Too small: expected ${issue.origin} to be ${adj}${issue.minimum.toString()}`;
      }
      case "invalid_format": {
        const _issue = issue;
        if (_issue.format === "starts_with") {
          return `Invalid string: must start with "${_issue.prefix}"`;
        }
        if (_issue.format === "ends_with")
          return `Invalid string: must end with "${_issue.suffix}"`;
        if (_issue.format === "includes")
          return `Invalid string: must include "${_issue.includes}"`;
        if (_issue.format === "regex")
          return `Invalid string: must match pattern ${_issue.pattern}`;
        return `Invalid ${FormatDictionary[_issue.format] ?? issue.format}`;
      }
      case "not_multiple_of":
        return `Invalid number: must be a multiple of ${issue.divisor}`;
      case "unrecognized_keys":
        return `Unrecognized key${issue.keys.length > 1 ? "s" : ""}: ${joinValues(issue.keys, ", ")}`;
      case "invalid_key":
        return `Invalid key in ${issue.origin}`;
      case "invalid_union":
        if (issue.options && Array.isArray(issue.options) && issue.options.length > 0) {
          const opts = issue.options.map((o) => `'${o}'`).join(" | ");
          return `Invalid discriminator value. Expected ${opts}`;
        }
        if (issue.inclusive === false) {
          return "Invalid input: more than one option matched";
        }
        return "Invalid input";
      case "invalid_element":
        return `Invalid value in ${issue.origin}`;
      default:
        return `Invalid input`;
    }
  };
};
var init_en = __esm(() => {
  init_util();
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/locales/index.js
var init_locales = () => {};

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/core/registries.js
class $ZodRegistry {
  constructor() {
    this._map = new WeakMap;
    this._idmap = new Map;
  }
  add(schema, ..._meta) {
    const meta = _meta[0];
    this._map.set(schema, meta);
    if (meta && typeof meta === "object" && "id" in meta) {
      this._idmap.set(meta.id, schema);
    }
    return this;
  }
  clear() {
    this._map = new WeakMap;
    this._idmap = new Map;
    return this;
  }
  remove(schema) {
    const meta = this._map.get(schema);
    if (meta && typeof meta === "object" && "id" in meta) {
      this._idmap.delete(meta.id);
    }
    this._map.delete(schema);
    return this;
  }
  get(schema) {
    const p = schema._zod.parent;
    if (p) {
      const pm = { ...this.get(p) ?? {} };
      delete pm.id;
      const f = { ...pm, ...this._map.get(schema) };
      return Object.keys(f).length ? f : undefined;
    }
    return this._map.get(schema);
  }
  has(schema) {
    return this._map.has(schema);
  }
}
function registry() {
  return new $ZodRegistry;
}
var _a2, globalRegistry;
var init_registries = __esm(() => {
  (_a2 = globalThis).__zod_globalRegistry ?? (_a2.__zod_globalRegistry = registry());
  globalRegistry = globalThis.__zod_globalRegistry;
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/core/compile.js
var INVALID, FALLBACK_FLAG, WHEN_DEFAULTED_CHECKS, PATTERN_IS_COMPLETE;
var init_compile = __esm(() => {
  INVALID = Symbol.for("zod.compile.invalid");
  FALLBACK_FLAG = Symbol.for("zod.compile.fallback");
  WHEN_DEFAULTED_CHECKS = new Set([
    "max_size",
    "min_size",
    "size_equals",
    "max_length",
    "min_length",
    "length_equals"
  ]);
  PATTERN_IS_COMPLETE = new Set([
    "cidrv4",
    "cuid",
    "cuid2",
    "date",
    "datetime",
    "duration",
    "e164",
    "email",
    "emoji",
    "ends_with",
    "guid",
    "includes",
    "ipv4",
    "ksuid",
    "lowercase",
    "mac",
    "nanoid",
    "regex",
    "starts_with",
    "time",
    "ulid",
    "uppercase",
    "uuid",
    "xid"
  ]);
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/core/api.js
function snapshotChecks(def) {
  if (def.checks)
    def.checks = [...def.checks];
  return def;
}
function _string(Class, params) {
  return new Class(snapshotChecks({ type: "string", ...normalizeParams(params) }));
}
function _email(Class, params) {
  return new Class({
    type: "string",
    format: "email",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _guid(Class, params) {
  return new Class({
    type: "string",
    format: "guid",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _uuid(Class, params) {
  return new Class({
    type: "string",
    format: "uuid",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _uuidv4(Class, params) {
  return new Class({
    type: "string",
    format: "uuid",
    check: "string_format",
    abort: false,
    version: "v4",
    ...normalizeParams(params)
  });
}
function _uuidv6(Class, params) {
  return new Class({
    type: "string",
    format: "uuid",
    check: "string_format",
    abort: false,
    version: "v6",
    ...normalizeParams(params)
  });
}
function _uuidv7(Class, params) {
  return new Class({
    type: "string",
    format: "uuid",
    check: "string_format",
    abort: false,
    version: "v7",
    ...normalizeParams(params)
  });
}
function _url(Class, params) {
  return new Class({
    type: "string",
    format: "url",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _emoji2(Class, params) {
  return new Class({
    type: "string",
    format: "emoji",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _nanoid(Class, params) {
  return new Class({
    type: "string",
    format: "nanoid",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _cuid(Class, params) {
  return new Class({
    type: "string",
    format: "cuid",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _cuid2(Class, params) {
  return new Class({
    type: "string",
    format: "cuid2",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _ulid(Class, params) {
  return new Class({
    type: "string",
    format: "ulid",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _xid(Class, params) {
  return new Class({
    type: "string",
    format: "xid",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _ksuid(Class, params) {
  return new Class({
    type: "string",
    format: "ksuid",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _ipv4(Class, params) {
  return new Class({
    type: "string",
    format: "ipv4",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _ipv6(Class, params) {
  return new Class({
    type: "string",
    format: "ipv6",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _cidrv4(Class, params) {
  return new Class({
    type: "string",
    format: "cidrv4",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _cidrv6(Class, params) {
  return new Class({
    type: "string",
    format: "cidrv6",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _base64(Class, params) {
  return new Class({
    type: "string",
    format: "base64",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _base64url(Class, params) {
  return new Class({
    type: "string",
    format: "base64url",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _e164(Class, params) {
  return new Class({
    type: "string",
    format: "e164",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _jwt(Class, params) {
  return new Class({
    type: "string",
    format: "jwt",
    check: "string_format",
    abort: false,
    ...normalizeParams(params)
  });
}
function _isoDateTime(Class, params) {
  return new Class({
    type: "string",
    format: "datetime",
    check: "string_format",
    offset: false,
    local: false,
    precision: null,
    ...normalizeParams(params)
  });
}
function _isoDate(Class, params) {
  return new Class({
    type: "string",
    format: "date",
    check: "string_format",
    ...normalizeParams(params)
  });
}
function _isoTime(Class, params) {
  return new Class({
    type: "string",
    format: "time",
    check: "string_format",
    precision: null,
    ...normalizeParams(params)
  });
}
function _isoDuration(Class, params) {
  return new Class({
    type: "string",
    format: "duration",
    check: "string_format",
    ...normalizeParams(params)
  });
}
function _number(Class, params) {
  return new Class(snapshotChecks({ type: "number", checks: [], ...normalizeParams(params) }));
}
function _int(Class, params) {
  return new Class({
    type: "number",
    check: "number_format",
    abort: false,
    format: "safeint",
    ...normalizeParams(params)
  });
}
function _boolean(Class, params) {
  return new Class({
    type: "boolean",
    ...normalizeParams(params)
  });
}
function _unknown(Class) {
  return new Class({
    type: "unknown"
  });
}
function _never(Class, params) {
  return new Class({
    type: "never",
    ...normalizeParams(params)
  });
}
function _lt(value, params) {
  return new $ZodCheckLessThan({
    check: "less_than",
    ...normalizeParams(params),
    value,
    inclusive: false
  });
}
function _lte(value, params) {
  return new $ZodCheckLessThan({
    check: "less_than",
    ...normalizeParams(params),
    value,
    inclusive: true
  });
}
function _gt(value, params) {
  return new $ZodCheckGreaterThan({
    check: "greater_than",
    ...normalizeParams(params),
    value,
    inclusive: false
  });
}
function _gte(value, params) {
  return new $ZodCheckGreaterThan({
    check: "greater_than",
    ...normalizeParams(params),
    value,
    inclusive: true
  });
}
function _multipleOf(value, params) {
  return new $ZodCheckMultipleOf({
    check: "multiple_of",
    ...normalizeParams(params),
    value
  });
}
function _maxLength(maximum, params) {
  const ch = new $ZodCheckMaxLength({
    check: "max_length",
    ...normalizeParams(params),
    maximum
  });
  return ch;
}
function _minLength(minimum, params) {
  return new $ZodCheckMinLength({
    check: "min_length",
    ...normalizeParams(params),
    minimum
  });
}
function _length(length, params) {
  return new $ZodCheckLengthEquals({
    check: "length_equals",
    ...normalizeParams(params),
    length
  });
}
function _regex(pattern, params) {
  return new $ZodCheckRegex({
    check: "string_format",
    format: "regex",
    ...normalizeParams(params),
    pattern
  });
}
function _lowercase(params) {
  return new $ZodCheckLowerCase({
    check: "string_format",
    format: "lowercase",
    ...normalizeParams(params)
  });
}
function _uppercase(params) {
  return new $ZodCheckUpperCase({
    check: "string_format",
    format: "uppercase",
    ...normalizeParams(params)
  });
}
function _includes(includes, params) {
  return new $ZodCheckIncludes({
    check: "string_format",
    format: "includes",
    ...normalizeParams(params),
    includes
  });
}
function _startsWith(prefix, params) {
  return new $ZodCheckStartsWith({
    check: "string_format",
    format: "starts_with",
    ...normalizeParams(params),
    prefix
  });
}
function _endsWith(suffix, params) {
  return new $ZodCheckEndsWith({
    check: "string_format",
    format: "ends_with",
    ...normalizeParams(params),
    suffix
  });
}
function _overwrite(tx) {
  return new $ZodCheckOverwrite({
    check: "overwrite",
    tx
  });
}
function _normalize(form) {
  return _overwrite((input) => input.normalize(form));
}
function _trim() {
  return _overwrite((input) => input.trim());
}
function _toLowerCase() {
  return _overwrite((input) => input.toLowerCase());
}
function _toUpperCase() {
  return _overwrite((input) => input.toUpperCase());
}
function _slugify() {
  return _overwrite((input) => slugify(input));
}
function _array(Class, element, params) {
  return new Class({
    type: "array",
    element,
    ...normalizeParams(params)
  });
}
function _refine(Class, fn, _params) {
  const schema = new Class({
    type: "custom",
    check: "custom",
    fn,
    ...normalizeParams(_params)
  });
  return schema;
}
function _superRefine(fn, params) {
  const ch = _check((payload) => {
    payload.addIssue = (issue2) => {
      if (typeof issue2 === "string") {
        payload.issues.push(issue(issue2, payload.value, ch._zod.def));
      } else {
        const _issue = issue2;
        if (_issue.fatal)
          _issue.continue = false;
        _issue.code ?? (_issue.code = "custom");
        if (!("input" in _issue))
          _issue.input = payload.value;
        _issue.inst ?? (_issue.inst = ch);
        _issue.continue ?? (_issue.continue = !ch._zod.def.abort);
        payload.issues.push(issue(_issue));
      }
    };
    return fn(payload.value, payload);
  }, params);
  return ch;
}
function _check(fn, params) {
  const ch = new $ZodCheck({
    check: "custom",
    ...normalizeParams(params)
  });
  ch._zod.check = fn;
  return ch;
}
var init_api = __esm(() => {
  init_checks();
  init_util();
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/core/to-json-schema.js
function assignProps(target, ...sources) {
  for (const source of sources) {
    for (const key of Reflect.ownKeys(source)) {
      if (Object.prototype.propertyIsEnumerable.call(source, key)) {
        assignProp(target, key, source[key]);
      }
    }
  }
  return target;
}
function initializeContext(params) {
  let target = params?.target ?? "draft-2020-12";
  if (target === "draft-4")
    target = "draft-04";
  if (target === "draft-7")
    target = "draft-07";
  return {
    processors: params.processors ?? {},
    metadataRegistry: params?.metadata ?? globalRegistry,
    target,
    unrepresentable: params?.unrepresentable ?? "throw",
    override: params?.override ?? (() => {}),
    io: params?.io ?? "output",
    counter: 0,
    seen: new Map,
    sharedDefsExtractedFor: undefined,
    sharedEmitDoneFor: undefined,
    cycles: params?.cycles ?? "ref",
    reused: params?.reused ?? "inline",
    intersections: [],
    deferred: [],
    external: params?.external ?? undefined
  };
}
function handleUnrepresentable(schema, ctx, json, params, message) {
  const result = typeof ctx.unrepresentable === "function" ? ctx.unrepresentable({ zodSchema: schema, path: params.path, message }) : ctx.unrepresentable;
  if (result === "any")
    return false;
  if (result === undefined || result === "throw")
    throw new Error(message);
  Object.assign(json, result);
  return true;
}
function processSchema(schema, ctx, _params = { path: [], schemaPath: [] }) {
  var _a;
  const def = schema._zod.def;
  const seen = ctx.seen.get(schema);
  if (seen) {
    seen.count++;
    const isCycle = _params.schemaPath.includes(schema);
    if (isCycle) {
      seen.cycle = _params.path;
    }
    return seen.schema;
  }
  const result = { schema: {}, count: 1, cycle: undefined, path: _params.path };
  ctx.seen.set(schema, result);
  ctx.sharedDefsExtractedFor = undefined;
  ctx.sharedEmitDoneFor = undefined;
  const overrideSchema = schema._zod.toJSONSchema?.();
  if (overrideSchema) {
    result.schema = overrideSchema;
  } else {
    const params = {
      ..._params,
      schemaPath: [..._params.schemaPath, schema],
      path: _params.path
    };
    if (schema._zod.processJSONSchema) {
      schema._zod.processJSONSchema(ctx, result.schema, params);
    } else {
      const _json = result.schema;
      const processor = ctx.processors[def.type];
      if (!processor) {
        throw new Error(`[toJSONSchema]: Non-representable type encountered: ${def.type}`);
      }
      processor(schema, ctx, _json, params);
    }
    const parent = schema._zod.parent;
    if (parent) {
      if (!result.ref)
        result.ref = parent;
      processSchema(parent, ctx, params);
      ctx.seen.get(parent).isParent = true;
    }
  }
  const meta = ctx.metadataRegistry.get(schema);
  if (meta)
    assignProps(result.schema, meta);
  if (ctx.io === "input" && isTransforming(schema)) {
    delete result.schema.examples;
    delete result.schema.default;
  }
  if (ctx.io === "input" && "_prefault" in result.schema)
    (_a = result.schema).default ?? (_a.default = result.schema._prefault);
  delete result.schema._prefault;
  const _result = ctx.seen.get(schema);
  return _result.schema;
}
function encodeJSONPointerSegment(segment) {
  return segment.replace(/~/g, "~0").replace(/\//g, "~1");
}
function extractDefs(ctx, schema) {
  const root = ctx.seen.get(schema);
  if (!root)
    throw new Error("Unprocessed schema. This is a bug in Zod.");
  if (ctx.external && ctx.sharedDefsExtractedFor === ctx.external)
    return;
  const idToSchema = new Map;
  for (const entry of ctx.seen.entries()) {
    const id = ctx.metadataRegistry.get(entry[0])?.id;
    if (id) {
      const existing = idToSchema.get(id);
      if (existing && existing !== entry[0]) {
        throw new Error(`Duplicate schema id "${id}" detected during JSON Schema conversion. Two different schemas cannot share the same id when converted together.`);
      }
      idToSchema.set(id, entry[0]);
    }
  }
  const makeURI = (entry) => {
    const defsSegment = ctx.target === "draft-2020-12" ? "$defs" : "definitions";
    if (ctx.external) {
      const externalId = ctx.external.registry.get(entry[0])?.id;
      const uriGenerator = ctx.external.uri ?? ((id) => id);
      if (externalId) {
        return { ref: uriGenerator(externalId) };
      }
      const id = entry[1].defId ?? entry[1].schema.id ?? `schema${ctx.counter++}`;
      entry[1].defId = id;
      return { defId: id, ref: `${uriGenerator("__shared")}#/${defsSegment}/${encodeJSONPointerSegment(id)}` };
    }
    const uriPrefix = `#`;
    const defUriPrefix = `${uriPrefix}/${defsSegment}/`;
    if (entry[1] === root && !entry[1].schema.id) {
      return { ref: uriPrefix };
    }
    const defId = entry[1].schema.id ?? `__schema${ctx.counter++}`;
    return { defId, ref: defUriPrefix + encodeJSONPointerSegment(defId) };
  };
  const extractToDef = (entry) => {
    if (entry[1].schema.$ref) {
      return;
    }
    const seen = entry[1];
    const { ref, defId } = makeURI(entry);
    seen.def = { ...seen.schema };
    if (defId)
      seen.defId = defId;
    const schema = seen.schema;
    for (const key in schema) {
      delete schema[key];
    }
    schema.$ref = ref;
  };
  if (ctx.cycles === "throw") {
    for (const entry of ctx.seen.entries()) {
      const seen = entry[1];
      if (seen.cycle) {
        throw new Error("Cycle detected: " + `#/${seen.cycle?.join("/")}/<root>` + '\n\nSet the `cycles` parameter to `"ref"` to resolve cyclical schemas with defs.');
      }
    }
  }
  for (const entry of ctx.seen.entries()) {
    const seen = entry[1];
    if (schema === entry[0]) {
      extractToDef(entry);
      continue;
    }
    if (ctx.external) {
      const ext = ctx.external.registry.get(entry[0])?.id;
      if (schema !== entry[0] && ext) {
        extractToDef(entry);
        continue;
      }
    }
    const id = ctx.metadataRegistry.get(entry[0])?.id;
    if (id) {
      extractToDef(entry);
      continue;
    }
    if (seen.cycle) {
      extractToDef(entry);
      continue;
    }
    if (seen.count > 1) {
      if (ctx.reused === "ref") {
        extractToDef(entry);
      }
    }
  }
  if (ctx.external)
    ctx.sharedDefsExtractedFor = ctx.external;
}
function compactTypeUnion(schema) {
  const options = schema.anyOf;
  if (!Array.isArray(options) || options.length === 0 || schema.type !== undefined)
    return;
  const types = [];
  for (const option of options) {
    if (!option || typeof option !== "object")
      return;
    compactTypeUnion(option);
    const keys = Object.keys(option);
    if (keys.length !== 1 || keys[0] !== "type")
      return;
    const type = option.type;
    for (const member of Array.isArray(type) ? type : [type]) {
      if (typeof member !== "string")
        return;
      if (!types.includes(member))
        types.push(member);
    }
  }
  delete schema.anyOf;
  schema.type = types.length === 1 ? types[0] : types;
}
function undeclaredConstraint(member) {
  const extra = member.additionalProperties;
  if (extra === undefined || extra === false || typeof extra !== "object" || extra === null)
    return null;
  return Object.keys(extra).length ? extra : null;
}
function foldObjects(members) {
  const objects = [];
  for (const member of members) {
    if (typeof member !== "object" || member.type !== "object")
      return null;
    for (const key in member) {
      if (!FOLDABLE_KEYS.has(key))
        return null;
    }
    objects.push(member);
  }
  const properties = {};
  const required = new Set;
  for (const object of objects) {
    for (const key in object.properties) {
      if (Object.prototype.hasOwnProperty.call(properties, key))
        continue;
      const parts = [];
      for (const other of objects) {
        const part = other.properties?.[key] ?? undeclaredConstraint(other);
        if (part === null || part === undefined)
          continue;
        if (!parts.some((seen) => JSON.stringify(seen) === JSON.stringify(part)))
          parts.push(part);
      }
      const merged = parts.length === 1 ? parts[0] : foldObjects(parts) ?? { allOf: parts };
      assignProp(properties, key, merged);
    }
    for (const key of object.required ?? [])
      required.add(key);
  }
  const folded = { type: "object", properties };
  if (required.size)
    folded.required = [...required];
  if (objects.every((object) => object.additionalProperties === false)) {
    folded.additionalProperties = false;
  } else {
    const constraints = [];
    for (const object of objects) {
      const constraint = undeclaredConstraint(object);
      if (constraint && !constraints.some((seen) => JSON.stringify(seen) === JSON.stringify(constraint)))
        constraints.push(constraint);
    }
    if (constraints.length === 1)
      folded.additionalProperties = constraints[0];
    else if (constraints.length > 1)
      folded.additionalProperties = { allOf: constraints };
  }
  return folded;
}
function foldIntersection(json) {
  const allOf = json.allOf;
  if (!Array.isArray(allOf) || allOf.length < 2)
    return;
  for (const key of FOLDABLE_KEYS)
    if (key in json)
      return;
  const unions = allOf.filter((m) => UNION_KEYS.some((k) => Array.isArray(m[k])));
  let folded = null;
  if (!unions.length) {
    folded = foldObjects(allOf);
  } else {
    const union = unions[0];
    const keyword = UNION_KEYS.find((k) => Array.isArray(union[k]));
    if (Object.keys(union).length !== 1)
      return;
    const rest = allOf.filter((m) => m !== union);
    const branches = union[keyword].map((branch) => foldObjects([...rest, branch]));
    if (branches.some((b) => !b))
      return;
    folded = { [keyword]: branches };
  }
  if (!folded)
    return;
  delete json.allOf;
  assignProps(json, folded);
}
function finalize(ctx, schema) {
  const root = ctx.seen.get(schema);
  if (!root)
    throw new Error("Unprocessed schema. This is a bug in Zod.");
  const flattenRef = (zodSchema) => {
    const seen = ctx.seen.get(zodSchema);
    if (seen.ref === null)
      return;
    const schema = seen.def ?? seen.schema;
    const _cached = { ...schema };
    const ref = seen.ref;
    seen.ref = null;
    if (ref) {
      flattenRef(ref);
      const refSeen = ctx.seen.get(ref);
      const refSchema = refSeen.schema;
      if (refSchema.$ref && (ctx.target === "draft-07" || ctx.target === "draft-04" || ctx.target === "openapi-3.0")) {
        schema.allOf = schema.allOf ?? [];
        schema.allOf.push(refSchema);
      } else {
        assignProps(schema, refSchema);
      }
      assignProps(schema, _cached);
      const isParentRef = zodSchema._zod.parent === ref;
      if (isParentRef) {
        for (const key in schema) {
          if (key === "$ref" || key === "allOf")
            continue;
          if (!(key in _cached)) {
            delete schema[key];
          }
        }
      }
      if (refSchema.$ref && refSeen.def) {
        for (const key in schema) {
          if (key === "$ref" || key === "allOf")
            continue;
          if (key in refSeen.def && JSON.stringify(schema[key]) === JSON.stringify(refSeen.def[key])) {
            delete schema[key];
          }
        }
      }
    }
    const parent = zodSchema._zod.parent;
    if (parent && parent !== ref) {
      flattenRef(parent);
      const parentSeen = ctx.seen.get(parent);
      if (parentSeen?.schema.$ref) {
        schema.$ref = parentSeen.schema.$ref;
        if (parentSeen.def) {
          for (const key in schema) {
            if (key === "$ref" || key === "allOf")
              continue;
            if (key in parentSeen.def && JSON.stringify(schema[key]) === JSON.stringify(parentSeen.def[key])) {
              delete schema[key];
            }
          }
        }
      }
    }
    ctx.override({
      zodSchema,
      jsonSchema: schema,
      path: seen.path ?? []
    });
  };
  if (!ctx.external || ctx.sharedEmitDoneFor !== ctx.external) {
    for (const entry of [...ctx.seen.entries()].reverse()) {
      flattenRef(entry[0]);
    }
    if (ctx.target !== "openapi-3.0") {
      for (const entry of ctx.seen.entries()) {
        compactTypeUnion(entry[1].def ?? entry[1].schema);
      }
    }
    for (const rewrite of ctx.deferred)
      rewrite();
    if (ctx.intersections.length) {
      const carriers = new Map;
      for (const seen of ctx.seen.values()) {
        for (const json of [seen.schema, seen.def]) {
          const allOf = json?.allOf;
          if (!Array.isArray(allOf))
            continue;
          const existing = carriers.get(allOf);
          if (existing)
            existing.push(json);
          else
            carriers.set(allOf, [json]);
        }
      }
      for (const allOf of ctx.intersections) {
        for (const json of carriers.get(allOf) ?? [])
          foldIntersection(json);
      }
    }
  }
  const result = {};
  if (ctx.target === "draft-2020-12") {
    result.$schema = "https://json-schema.org/draft/2020-12/schema";
  } else if (ctx.target === "draft-07") {
    result.$schema = "http://json-schema.org/draft-07/schema#";
  } else if (ctx.target === "draft-04") {
    result.$schema = "http://json-schema.org/draft-04/schema#";
  } else if (ctx.target === "openapi-3.0") {}
  if (ctx.external?.uri) {
    const id = ctx.external.registry.get(schema)?.id;
    if (!id)
      throw new Error("Schema is missing an `id` property");
    result.$id = ctx.external.uri(id);
  }
  assignProps(result, root.defId ? root.schema : root.def ?? root.schema);
  const rootMetaId = ctx.metadataRegistry.get(schema)?.id;
  if (rootMetaId !== undefined && result.id === rootMetaId)
    delete result.id;
  const defs = ctx.external?.defs ?? {};
  if (!ctx.external || ctx.sharedEmitDoneFor !== ctx.external) {
    for (const entry of ctx.seen.entries()) {
      const seen = entry[1];
      if (seen.def && seen.defId) {
        if (seen.def.id === seen.defId)
          delete seen.def.id;
        assignProp(defs, seen.defId, seen.def);
      }
    }
  }
  if (ctx.external)
    ctx.sharedEmitDoneFor = ctx.external;
  if (ctx.external) {} else {
    if (Object.keys(defs).length > 0) {
      if (ctx.target === "draft-2020-12") {
        result.$defs = defs;
      } else {
        result.definitions = defs;
      }
    }
  }
  try {
    const finalized = JSON.parse(JSON.stringify(result));
    Object.defineProperty(finalized, "~standard", {
      value: {
        ...schema["~standard"],
        jsonSchema: {
          input: createStandardJSONSchemaMethod(schema, "input", ctx.processors),
          output: createStandardJSONSchemaMethod(schema, "output", ctx.processors)
        }
      },
      enumerable: false,
      writable: false
    });
    return finalized;
  } catch (_err) {
    throw new Error("Error converting schema to JSON.");
  }
}
function isTransforming(_schema, _ctx) {
  const ctx = _ctx ?? { seen: new Set };
  if (ctx.seen.has(_schema))
    return false;
  ctx.seen.add(_schema);
  const def = _schema._zod.def;
  if (def.type === "transform")
    return true;
  if (def.type === "array")
    return isTransforming(def.element, ctx);
  if (def.type === "set")
    return isTransforming(def.valueType, ctx);
  if (def.type === "lazy")
    return isTransforming(def.getter(), ctx);
  if (def.type === "promise" || def.type === "optional" || def.type === "nonoptional" || def.type === "nullable" || def.type === "readonly" || def.type === "default" || def.type === "prefault" || def.type === "catch") {
    return isTransforming(def.innerType, ctx);
  }
  if (def.type === "intersection") {
    return isTransforming(def.left, ctx) || isTransforming(def.right, ctx);
  }
  if (def.type === "record" || def.type === "map") {
    return isTransforming(def.keyType, ctx) || isTransforming(def.valueType, ctx);
  }
  if (def.type === "pipe") {
    if (_schema._zod.traits.has("$ZodCodec"))
      return true;
    return isTransforming(def.in, ctx) || isTransforming(def.out, ctx);
  }
  if (def.type === "object") {
    for (const key in def.shape) {
      if (isTransforming(def.shape[key], ctx))
        return true;
    }
    return false;
  }
  if (def.type === "union") {
    for (const option of def.options) {
      if (isTransforming(option, ctx))
        return true;
    }
    return false;
  }
  if (def.type === "tuple") {
    for (const item of def.items) {
      if (isTransforming(item, ctx))
        return true;
    }
    if (def.rest && isTransforming(def.rest, ctx))
      return true;
    return false;
  }
  return false;
}
var FOLDABLE_KEYS, UNION_KEYS, createToJSONSchemaMethod = (schema, processors = {}) => (params) => {
  const ctx = initializeContext({ ...params, processors });
  processSchema(schema, ctx);
  extractDefs(ctx, schema);
  return finalize(ctx, schema);
}, createStandardJSONSchemaMethod = (schema, io, processors = {}) => (params) => {
  const { libraryOptions, target } = params ?? {};
  const ctx = initializeContext({ ...libraryOptions ?? {}, target, io, processors });
  processSchema(schema, ctx);
  extractDefs(ctx, schema);
  return finalize(ctx, schema);
};
var init_to_json_schema = __esm(() => {
  init_registries();
  init_util();
  FOLDABLE_KEYS = new Set(["type", "properties", "required", "additionalProperties"]);
  UNION_KEYS = ["oneOf", "anyOf"];
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/core/json-schema-processors.js
function aggregateChecks(schema) {
  const agg = {};
  const def = schema._zod.def;
  const list = schema._zod.traits.has("$ZodCheck") ? [schema, ...def.checks ?? []] : def.checks ?? [];
  for (const ch of list)
    contributors[ch._zod.def.check]?.(agg, ch._zod.def);
  const bag = schema._zod.bag;
  if (bag.minimum !== undefined)
    narrowMin(agg, "minimum", bag.minimum);
  if (bag.exclusiveMinimum !== undefined)
    narrowMin(agg, "exclusiveMinimum", bag.exclusiveMinimum);
  if (bag.maximum !== undefined)
    narrowMax(agg, "maximum", bag.maximum);
  if (bag.exclusiveMaximum !== undefined)
    narrowMax(agg, "exclusiveMaximum", bag.exclusiveMaximum);
  if (bag.multipleOf !== undefined)
    addDivisor(agg, bag.multipleOf);
  if (bag.format !== undefined) {
    agg.format ?? (agg.format = bag.format);
    if (bag.format.includes("int"))
      agg.isInt = true;
  }
  if (bag.mime)
    intersectMime(agg, bag.mime);
  for (const pattern of bag.patterns ?? [])
    addPattern(agg, pattern);
  return agg;
}
function inputOptin(schema) {
  const def = schema._zod.def;
  if (def.type === "pipe" && def.in._zod.traits.has("$ZodTransform")) {
    return inputOptin(def.out);
  }
  if (def.type === "catch") {
    return inputOptin(def.innerType);
  }
  return schema._zod.optin;
}
function stringifyKeyNames(bySchema, json, visited) {
  if (json.$ref) {
    if (visited.has(json))
      return json;
    visited.add(json);
    const def = bySchema.get(json)?.def;
    if (!def)
      return json;
    const inlined = stringifyKeyNames(bySchema, def, visited);
    return inlined === def ? json : inlined;
  }
  for (const keyword of ["anyOf", "oneOf"]) {
    const branches = json[keyword];
    if (!Array.isArray(branches))
      continue;
    const mapped = branches.map((branch) => stringifyKeyNames(bySchema, branch, visited));
    if (mapped.some((branch, i) => branch !== branches[i]))
      json = { ...json, [keyword]: mapped };
  }
  const types = Array.isArray(json.type) ? json.type : [json.type];
  const numericType = !types.includes("string") && types.some((t) => t === "number" || t === "integer");
  const values = json.enum ?? (json.const !== undefined ? [json.const] : undefined);
  if (!numericType && !values?.some((v) => typeof v === "number"))
    return json;
  const { minimum, maximum, exclusiveMinimum, exclusiveMaximum, multipleOf, format, id, ...rest } = json;
  if (rest.enum)
    rest.enum = rest.enum.map((v) => typeof v === "number" ? String(v) : v);
  else if (typeof rest.const === "number")
    rest.const = String(rest.const);
  if (!numericType)
    return rest;
  rest.type = "string";
  if (!values)
    rest.pattern = (types.includes("number") ? number : integer).source;
  return rest;
}
function rewriteKeyNames(ctx) {
  const bySchema = new Map;
  for (const entry of ctx.seen.values()) {
    if (entry.def && !bySchema.has(entry.schema))
      bySchema.set(entry.schema, entry);
  }
  const rewrites = new Map;
  for (const record of pendingRecords.get(ctx) ?? []) {
    const seen = ctx.seen.get(record);
    const names = (seen?.def ?? seen?.schema)?.propertyNames;
    if (!names || names === true || rewrites.has(names))
      continue;
    const rewritten = stringifyKeyNames(bySchema, names, new Set);
    if (rewritten !== names)
      rewrites.set(names, rewritten);
  }
  if (!rewrites.size)
    return;
  for (const entry of ctx.seen.values()) {
    for (const carrier of [entry.schema, entry.def]) {
      const rewritten = carrier && rewrites.get(carrier.propertyNames);
      if (rewritten)
        carrier.propertyNames = rewritten;
    }
  }
}
function serializeDefaultValue(value, schema, ctx, json, params) {
  let unrepresentable = false;
  const serialized = JSON.stringify(value, (_, val) => {
    if (typeof val !== "bigint")
      return val;
    unrepresentable = true;
    return null;
  });
  if (!unrepresentable)
    return JSON.parse(serialized);
  handleUnrepresentable(schema, ctx, json, params, "BigInt defaults cannot be represented in JSON Schema");
  return UNREPRESENTABLE_DEFAULT;
}
var narrowMin = (agg, key, value) => {
  if (agg[key] === undefined || value > agg[key])
    agg[key] = value;
}, narrowMax = (agg, key, value) => {
  if (agg[key] === undefined || value < agg[key])
    agg[key] = value;
}, narrowBoth = (agg, value) => {
  narrowMin(agg, "minimum", value);
  narrowMax(agg, "maximum", value);
}, addDivisor = (agg, value) => {
  agg.multipleOf ?? (agg.multipleOf = []);
  if (!agg.multipleOf.includes(value))
    agg.multipleOf.push(value);
}, addPattern = (agg, pattern) => {
  agg.patterns ?? (agg.patterns = new Set);
  agg.patterns.add(pattern);
}, intersectMime = (agg, mime) => {
  agg.mime = agg.mime ? agg.mime.filter((m) => mime.includes(m)) : [...mime];
}, setFormat = (agg, format) => {
  agg.format = format;
  if (format.includes("int"))
    agg.isInt = true;
}, minContributor = (agg, def) => narrowMin(agg, "minimum", def.minimum), maxContributor = (agg, def) => narrowMax(agg, "maximum", def.maximum), formatContributor = (ranges) => (agg, def) => {
  setFormat(agg, def.format);
  const [minimum, maximum] = ranges[def.format];
  narrowMin(agg, "minimum", minimum);
  narrowMax(agg, "maximum", maximum);
}, contributors, formatMap, exactPatterns, exactPattern = (p) => exactPatterns.get(p) ?? p, stringProcessor = (schema, ctx, _json, _params) => {
  const json = _json;
  json.type = "string";
  const { minimum, maximum, format, patterns, contentEncoding, laxFormat } = aggregateChecks(schema);
  if (typeof minimum === "number")
    json.minLength = minimum;
  if (typeof maximum === "number")
    json.maxLength = maximum;
  if (format) {
    json.format = formatMap[format] ?? format;
    if (json.format === "")
      delete json.format;
    if (format === "time" || laxFormat) {
      delete json.format;
    }
  }
  if (contentEncoding)
    json.contentEncoding = contentEncoding;
  if (patterns && patterns.size > 0) {
    const patternList = [...patterns].map(exactPattern);
    if (patternList.length === 1)
      json.pattern = patternList[0].source;
    else if (patternList.length > 1) {
      json.allOf = [
        ...patternList.map((regex) => ({
          ...ctx.target === "draft-07" || ctx.target === "draft-04" || ctx.target === "openapi-3.0" ? { type: "string" } : {},
          pattern: regex.source
        }))
      ];
    }
  }
}, numberProcessor = (schema, ctx, _json, params) => {
  const json = _json;
  const { minimum, maximum, multipleOf, exclusiveMaximum, exclusiveMinimum, isInt } = aggregateChecks(schema);
  json.type = isInt ? "integer" : "number";
  const exMin = typeof exclusiveMinimum === "number" && exclusiveMinimum >= (minimum ?? Number.NEGATIVE_INFINITY);
  const exMax = typeof exclusiveMaximum === "number" && exclusiveMaximum <= (maximum ?? Number.POSITIVE_INFINITY);
  const legacy = ctx.target === "draft-04" || ctx.target === "openapi-3.0";
  if (exMin) {
    if (legacy) {
      json.minimum = exclusiveMinimum;
      json.exclusiveMinimum = true;
    } else {
      json.exclusiveMinimum = exclusiveMinimum;
    }
  } else if (typeof minimum === "number") {
    json.minimum = minimum;
  }
  if (exMax) {
    if (legacy) {
      json.maximum = exclusiveMaximum;
      json.exclusiveMaximum = true;
    } else {
      json.exclusiveMaximum = exclusiveMaximum;
    }
  } else if (typeof maximum === "number") {
    json.maximum = maximum;
  }
  if (multipleOf) {
    const divisors = new Set;
    for (const divisor of multipleOf) {
      if (Number.isFinite(divisor) && divisor !== 0)
        divisors.add(Math.abs(divisor));
      else
        handleUnrepresentable(schema, ctx, json, params, `A multipleOf divisor of ${divisor} cannot be represented in JSON Schema`);
    }
    const [first, ...rest] = divisors;
    if (first !== undefined)
      json.multipleOf = first;
    if (rest.length)
      json.allOf = [...json.allOf ?? [], ...rest.map((m) => ({ multipleOf: m }))];
  }
}, booleanProcessor = (_schema, _ctx, json, _params) => {
  json.type = "boolean";
}, neverProcessor = (_schema, _ctx, json, _params) => {
  json.not = {};
}, unknownProcessor = (_schema, _ctx, _json, _params) => {}, enumProcessor = (schema, _ctx, json, _params) => {
  const def = schema._zod.def;
  const values = getEnumValues(def.entries);
  if (values.length === 0) {
    json.not = {};
    return;
  }
  if (values.every((v) => typeof v === "number"))
    json.type = "number";
  if (values.every((v) => typeof v === "string"))
    json.type = "string";
  json.enum = values;
}, customProcessor = (schema, ctx, json, params) => {
  handleUnrepresentable(schema, ctx, json, params, "Custom types cannot be represented in JSON Schema");
}, transformProcessor = (schema, ctx, json, params) => {
  handleUnrepresentable(schema, ctx, json, params, "Transforms cannot be represented in JSON Schema");
}, arrayProcessor = (schema, ctx, _json, params) => {
  const json = _json;
  const def = schema._zod.def;
  const { minimum, maximum } = aggregateChecks(schema);
  if (typeof minimum === "number")
    json.minItems = minimum;
  if (typeof maximum === "number")
    json.maxItems = maximum;
  json.type = "array";
  json.items = processSchema(def.element, ctx, {
    ...params,
    path: [...params.path, "items"]
  });
}, objectProcessor = (schema, ctx, _json, params) => {
  const json = _json;
  const def = schema._zod.def;
  const shape = def.shape;
  const symbolKeys = Object.getOwnPropertySymbols(shape);
  if (symbolKeys.length && handleUnrepresentable(schema, ctx, json, params, "Symbol keys cannot be represented in JSON Schema")) {
    return;
  }
  json.type = "object";
  json.properties = {};
  for (const key in shape) {
    assignProp(json.properties, key, processSchema(shape[key], ctx, {
      ...params,
      path: [...params.path, "properties", key]
    }));
  }
  const requiredKeys = [];
  for (const key of Object.keys(shape)) {
    const field = def.shape[key];
    if (ctx.io === "input" ? inputOptin(field) === undefined : field._zod.optout === undefined) {
      requiredKeys.push(key);
    }
  }
  if (requiredKeys.length > 0) {
    json.required = requiredKeys;
  }
  if (def.catchall?._zod.def.type === "never") {
    json.additionalProperties = false;
  } else if (!def.catchall) {
    if (ctx.io === "output")
      json.additionalProperties = false;
  } else if (def.catchall) {
    json.additionalProperties = processSchema(def.catchall, ctx, {
      ...params,
      path: [...params.path, "additionalProperties"]
    });
  }
}, unionProcessor = (schema, ctx, json, params) => {
  const def = schema._zod.def;
  const isExclusive = def.inclusive === false;
  const options = def.options.map((x, i) => processSchema(x, ctx, {
    ...params,
    path: [...params.path, isExclusive ? "oneOf" : "anyOf", i]
  }));
  if (isExclusive) {
    json.oneOf = options;
  } else {
    json.anyOf = options;
  }
}, intersectionProcessor = (schema, ctx, json, params) => {
  const def = schema._zod.def;
  const a = processSchema(def.left, ctx, {
    ...params,
    path: [...params.path, "allOf", 0]
  });
  const b = processSchema(def.right, ctx, {
    ...params,
    path: [...params.path, "allOf", 1]
  });
  const isSimpleIntersection = (val) => ("allOf" in val) && Object.keys(val).length === 1;
  const allOf = [
    ...isSimpleIntersection(a) ? a.allOf : [a],
    ...isSimpleIntersection(b) ? b.allOf : [b]
  ];
  json.allOf = allOf;
  ctx.intersections.push(allOf);
}, pendingRecords, recordProcessor = (schema, ctx, _json, params) => {
  const json = _json;
  const def = schema._zod.def;
  json.type = "object";
  const keyType = def.keyType;
  const patterns = aggregateChecks(keyType).patterns;
  if (def.mode === "loose" && patterns && patterns.size > 0) {
    const valueSchema = processSchema(def.valueType, ctx, {
      ...params,
      path: [...params.path, "patternProperties", "*"]
    });
    json.patternProperties = {};
    for (const pattern of patterns) {
      assignProp(json.patternProperties, exactPattern(pattern).source, valueSchema);
    }
  } else {
    if (ctx.target === "draft-07" || ctx.target === "draft-2020-12") {
      json.propertyNames = processSchema(def.keyType, ctx, {
        ...params,
        path: [...params.path, "propertyNames"]
      });
      let pending = pendingRecords.get(ctx);
      if (!pending) {
        pending = [];
        pendingRecords.set(ctx, pending);
        ctx.deferred.push(() => rewriteKeyNames(ctx));
      }
      pending.push(schema);
    }
    json.additionalProperties = processSchema(def.valueType, ctx, {
      ...params,
      path: [...params.path, "additionalProperties"]
    });
  }
  const keyValues = keyType._zod.values;
  const omittableOnInput = ctx.io === "input" && inputOptin(def.valueType) !== undefined;
  if (keyValues && !def.partial && !omittableOnInput) {
    const validKeyValues = [...keyValues].filter((v) => typeof v === "string" || typeof v === "number");
    if (validKeyValues.length > 0) {
      json.required = validKeyValues.map(String);
    }
  }
}, nullableProcessor = (schema, ctx, json, params) => {
  const def = schema._zod.def;
  const inner = processSchema(def.innerType, ctx, params);
  const seen = ctx.seen.get(schema);
  if (ctx.target === "openapi-3.0") {
    seen.ref = def.innerType;
    json.nullable = true;
  } else {
    json.anyOf = [inner, { type: "null" }];
  }
}, nonoptionalProcessor = (schema, ctx, _json, params) => {
  const def = schema._zod.def;
  processSchema(def.innerType, ctx, params);
  const seen = ctx.seen.get(schema);
  seen.ref = def.innerType;
}, UNREPRESENTABLE_DEFAULT, defaultProcessor = (schema, ctx, json, params) => {
  const def = schema._zod.def;
  processSchema(def.innerType, ctx, params);
  const seen = ctx.seen.get(schema);
  seen.ref = def.innerType;
  const value = serializeDefaultValue(def.defaultValue, schema, ctx, json, params);
  if (value !== UNREPRESENTABLE_DEFAULT)
    json.default = value;
}, prefaultProcessor = (schema, ctx, json, params) => {
  const def = schema._zod.def;
  processSchema(def.innerType, ctx, params);
  const seen = ctx.seen.get(schema);
  seen.ref = def.innerType;
  if (ctx.io !== "input")
    return;
  const value = serializeDefaultValue(def.defaultValue, schema, ctx, json, params);
  if (value !== UNREPRESENTABLE_DEFAULT)
    json._prefault = value;
}, catchProcessor = (schema, ctx, json, params) => {
  const def = schema._zod.def;
  processSchema(def.innerType, ctx, params);
  const seen = ctx.seen.get(schema);
  seen.ref = def.innerType;
  let catchValue;
  try {
    catchValue = def.catchValue(undefined);
  } catch {
    handleUnrepresentable(schema, ctx, json, params, "Dynamic catch values are not supported in JSON Schema");
    return;
  }
  json.default = catchValue;
}, pipeProcessor = (schema, ctx, _json, params) => {
  const def = schema._zod.def;
  const inIsTransform = def.in._zod.traits.has("$ZodTransform");
  const innerType = ctx.io === "input" ? inIsTransform ? def.out : def.in : def.out;
  processSchema(innerType, ctx, params);
  const seen = ctx.seen.get(schema);
  seen.ref = innerType;
}, readonlyProcessor = (schema, ctx, json, params) => {
  const def = schema._zod.def;
  processSchema(def.innerType, ctx, params);
  const seen = ctx.seen.get(schema);
  seen.ref = def.innerType;
  json.readOnly = true;
}, optionalProcessor = (schema, ctx, _json, params) => {
  const def = schema._zod.def;
  processSchema(def.innerType, ctx, params);
  const seen = ctx.seen.get(schema);
  seen.ref = def.innerType;
};
var init_json_schema_processors = __esm(() => {
  init_regexes();
  init_schemas();
  init_to_json_schema();
  init_util();
  contributors = {
    greater_than: (agg, def) => narrowMin(agg, def.inclusive ? "minimum" : "exclusiveMinimum", def.value),
    less_than: (agg, def) => narrowMax(agg, def.inclusive ? "maximum" : "exclusiveMaximum", def.value),
    multiple_of: (agg, def) => addDivisor(agg, def.value),
    number_format: formatContributor(NUMBER_FORMAT_RANGES),
    bigint_format: formatContributor(BIGINT_FORMAT_RANGES),
    min_length: minContributor,
    max_length: maxContributor,
    length_equals: (agg, def) => narrowBoth(agg, def.length),
    min_size: minContributor,
    max_size: maxContributor,
    size_equals: (agg, def) => narrowBoth(agg, def.size),
    string_format: (agg, def) => {
      setFormat(agg, def.format);
      if (def.pattern)
        addPattern(agg, def.pattern);
      if (def.format === "base64" || def.format === "base64url")
        agg.contentEncoding = def.format;
      if (def.local || def.precision === -1)
        agg.laxFormat = true;
    },
    mime_type: (agg, def) => intersectMime(agg, def.mime)
  };
  formatMap = {
    guid: "uuid",
    url: "uri",
    datetime: "date-time",
    json_string: "json-string",
    regex: ""
  };
  exactPatterns = new Map([
    [base64Charset, base64],
    [base64urlCharset, base64url]
  ]);
  pendingRecords = new WeakMap;
  UNREPRESENTABLE_DEFAULT = Symbol();
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/core/json-schema.js
var init_json_schema = () => {};

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/core/index.js
var init_core2 = __esm(() => {
  init_util();
  init_regexes();
  init_locales();
  init_json_schema();
  init_core();
  init_parse();
  init_errors();
  init_schemas();
  init_memoizer();
  init_checks();
  init_versions();
  init_registries();
  init_compile();
  init_api();
  init_to_json_schema();
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/classic/checks.js
var init_checks2 = __esm(() => {
  init_core2();
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/classic/errors.js
function _lazyMethod(proto, key, make) {
  Object.defineProperty(proto, key, {
    configurable: true,
    enumerable: false,
    get() {
      const value = make(this);
      Object.defineProperty(this, key, { value, configurable: true, writable: true });
      return value;
    },
    set(value) {
      Object.defineProperty(this, key, { value, configurable: true, writable: true });
    }
  });
}
var _installedErrorProtos, initializer2 = (inst, issues) => {
  $ZodError.init(inst, issues);
  inst.name = "ZodError";
  const proto = Object.getPrototypeOf(inst);
  if (_installedErrorProtos.has(proto))
    return;
  _installedErrorProtos.add(proto);
  _lazyMethod(proto, "format", (self) => (mapper) => formatError(self, mapper));
  _lazyMethod(proto, "flatten", (self) => (mapper) => flattenError(self, mapper));
  _lazyMethod(proto, "addIssue", (self) => (issue) => {
    self.issues.push(issue);
    self.message = JSON.stringify(self.issues, jsonStringifyReplacer, 2);
  });
  _lazyMethod(proto, "addIssues", (self) => (issues) => {
    self.issues.push(...issues);
    self.message = JSON.stringify(self.issues, jsonStringifyReplacer, 2);
  });
  Object.defineProperty(proto, "isEmpty", {
    configurable: true,
    enumerable: false,
    get() {
      return this.issues.length === 0;
    }
  });
}, ZodRealError;
var init_errors2 = __esm(() => {
  init_core2();
  init_core2();
  init_util();
  _installedErrorProtos = /* @__PURE__ */ new WeakSet([Object.prototype, Error.prototype]);
  ZodRealError = /* @__PURE__ */ $constructor("ZodError", initializer2, undefined, {
    Parent: Error
  });
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/classic/parse.js
var parse2, parseAsync, safeParse, safeParseAsync, encode, decode, encodeAsync, decodeAsync, safeEncode, safeDecode, safeEncodeAsync, safeDecodeAsync;
var init_parse2 = __esm(() => {
  init_core2();
  init_errors2();
  init_core2();
  parse2 = /* @__PURE__ */ _parse(ZodRealError);
  parseAsync = /* @__PURE__ */ _parseAsync(ZodRealError);
  safeParse = /* @__PURE__ */ _safeParse(ZodRealError);
  safeParseAsync = /* @__PURE__ */ _safeParseAsync(ZodRealError);
  encode = /* @__PURE__ */ _encode(ZodRealError);
  decode = /* @__PURE__ */ _decode(ZodRealError);
  encodeAsync = /* @__PURE__ */ _encodeAsync(ZodRealError);
  decodeAsync = /* @__PURE__ */ _decodeAsync(ZodRealError);
  safeEncode = /* @__PURE__ */ _safeEncode(ZodRealError);
  safeDecode = /* @__PURE__ */ _safeDecode(ZodRealError);
  safeEncodeAsync = /* @__PURE__ */ _safeEncodeAsync(ZodRealError);
  safeDecodeAsync = /* @__PURE__ */ _safeDecodeAsync(ZodRealError);
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/classic/schemas.js
function _ensureDefaultLocale() {
  if (!globalConfig.localeError)
    config(en_default());
}
function _ensureDefaultMemoizer() {
  if (!globalConfig.memoizer)
    config({ memoizer: memoizer() });
}
function string2(params) {
  return _string(ZodString, params);
}
function number2(params) {
  return _number(ZodNumber, params);
}
function int(params) {
  return _int(ZodNumberFormat, params);
}
function boolean2(params) {
  return _boolean(ZodBoolean, params);
}
function unknown() {
  return _unknown(ZodUnknown);
}
function never(params) {
  return _never(ZodNever, params);
}
function array(element, params) {
  return _array(ZodArray, element, params);
}
function object(shape, params) {
  const def = {
    type: "object",
    shape: shape ?? {},
    ...normalizeParams(params)
  };
  return new ZodObject(def);
}
function union(options, params) {
  return new ZodUnion({
    type: "union",
    options,
    ...normalizeParams(params)
  });
}
function intersection(left, right) {
  return new ZodIntersection({
    type: "intersection",
    left,
    right
  });
}
function record(keyType, valueType, params) {
  if (!valueType || !valueType._zod) {
    return new ZodRecord({
      type: "record",
      keyType: string2(),
      valueType: keyType,
      ...normalizeParams(valueType)
    });
  }
  return new ZodRecord({
    type: "record",
    keyType,
    valueType,
    ...normalizeParams(params)
  });
}
function _enum(values, params) {
  const entries = Array.isArray(values) ? Object.fromEntries(values.map((v) => [v, v])) : values;
  return new ZodEnum({
    type: "enum",
    entries,
    ...normalizeParams(params)
  });
}
function transform(fn) {
  return new ZodTransform({
    type: "transform",
    transform: fn
  });
}
function optional(innerType) {
  return new ZodOptional({
    type: "optional",
    innerType
  });
}
function exactOptional(innerType) {
  return new ZodExactOptional({
    type: "optional",
    innerType
  });
}
function nullable(innerType) {
  return new ZodNullable({
    type: "nullable",
    innerType
  });
}
function _default(innerType, defaultValue) {
  return new ZodDefault({
    type: "default",
    innerType,
    get defaultValue() {
      return typeof defaultValue === "function" ? defaultValue() : shallowClone(defaultValue);
    }
  });
}
function prefault(innerType, defaultValue) {
  return new ZodPrefault({
    type: "prefault",
    innerType,
    get defaultValue() {
      return typeof defaultValue === "function" ? defaultValue() : shallowClone(defaultValue);
    }
  });
}
function nonoptional(innerType, params) {
  return new ZodNonOptional({
    type: "nonoptional",
    innerType,
    ...normalizeParams(params)
  });
}
function _catch(innerType, catchValue) {
  return new ZodCatch({
    type: "catch",
    innerType,
    catchValue: typeof catchValue === "function" ? catchValue : constantCatch(catchValue)
  });
}
function pipe(in_, out) {
  return new ZodPipe({
    type: "pipe",
    in: in_,
    out
  });
}
function readonly(innerType) {
  return new ZodReadonly({
    type: "readonly",
    innerType
  });
}
function refine(fn, _params = {}) {
  return _refine(ZodCustom, fn, _params);
}
function superRefine(fn, params) {
  return _superRefine(fn, params);
}
var ZodType, _ZodString, ZodString, ZodStringFormat, ZodISODateTime, ZodISODate, ZodISOTime, ZodISODuration, ZodEmail, ZodGUID, ZodUUID, ZodURL, ZodEmoji, ZodNanoID, ZodCUID, ZodCUID2, ZodULID, ZodXID, ZodKSUID, ZodIPv4, ZodIPv6, ZodCIDRv4, ZodCIDRv6, ZodBase64, ZodBase64URL, ZodE164, ZodJWT, ZodNumber, ZodNumberFormat, ZodBoolean, ZodUnknown, ZodNever, ZodArray, ZodObject, ZodUnion, ZodIntersection, ZodRecord, ZodEnum, ZodTransform, ZodOptional, ZodExactOptional, ZodNullable, ZodDefault, ZodPrefault, ZodNonOptional, ZodCatch, ZodPipe, ZodReadonly, ZodCustom;
var init_schemas2 = __esm(() => {
  init_core2();
  init_core2();
  init_json_schema_processors();
  init_to_json_schema();
  init_en();
  init_checks2();
  init_parse2();
  ZodType = /* @__PURE__ */ $constructor("ZodType", (inst, def) => {
    _ensureDefaultLocale();
    $ZodType.init(inst, def);
    inst.def = def;
    inst.type = def.type;
    return inst;
  }, {
    check(...chks) {
      const def = this.def;
      return this.clone(mergeDefs(def, {
        checks: [
          ...def.checks ?? [],
          ...chks.map((ch) => typeof ch === "function" ? { _zod: { check: ch, def: { check: "custom" }, onattach: [] } } : ch)
        ]
      }), { parent: true });
    },
    with(...chks) {
      return this.check(...chks);
    },
    clone(def, params) {
      return clone(this, def, params);
    },
    brand() {
      return this;
    },
    register(reg, meta) {
      reg.add(this, meta);
      return this;
    },
    refine(check, params) {
      return this.check(refine(check, params));
    },
    superRefine(refinement, params) {
      return this.check(superRefine(refinement, params));
    },
    overwrite(fn) {
      return this.check(_overwrite(fn));
    },
    optional() {
      return optional(this);
    },
    exactOptional() {
      return exactOptional(this);
    },
    nullable() {
      return nullable(this);
    },
    nullish() {
      return optional(nullable(this));
    },
    nonoptional(params) {
      return nonoptional(this, params);
    },
    array() {
      return array(this);
    },
    or(arg) {
      return union([this, arg]);
    },
    and(arg) {
      return intersection(this, arg);
    },
    transform(tx) {
      return pipe(this, transform(tx));
    },
    default(d) {
      return _default(this, d);
    },
    prefault(d) {
      return prefault(this, d);
    },
    catch(params) {
      return _catch(this, params);
    },
    pipe(target) {
      return pipe(this, target);
    },
    readonly() {
      return readonly(this);
    },
    describe(description) {
      const cl = this.clone();
      globalRegistry.add(cl, { description });
      return cl;
    },
    meta(...args) {
      if (args.length === 0)
        return globalRegistry.get(this);
      const cl = this.clone();
      globalRegistry.add(cl, args[0]);
      return cl;
    },
    isOptional() {
      return this.safeParse(undefined).success;
    },
    isNullable() {
      return this.safeParse(null).success;
    },
    apply(fn, ...args) {
      return args.length === 0 ? fn(this) : fn(this, ...args);
    },
    get "~standard"() {
      return hide(this, "~standard", {
        ...standardProps(this),
        jsonSchema: {
          input: createStandardJSONSchemaMethod(this, "input"),
          output: createStandardJSONSchemaMethod(this, "output")
        }
      });
    },
    set "~standard"(value) {
      own(this, "~standard", value);
    },
    parse: function _parse(data, params) {
      return parse2(this, data, params, { callee: _parse });
    },
    parseAsync: async function _parseAsync(data, params) {
      return await parseAsync(this, data, params, { callee: _parseAsync });
    },
    safeParse(data, params) {
      return safeParse(this, data, params);
    },
    async safeParseAsync(data, params) {
      return safeParseAsync(this, data, params);
    },
    get spa() {
      return this?.safeParseAsync;
    },
    set spa(value) {
      own(this, "spa", value);
    },
    validate(data, params) {
      return validate(this, data, params);
    },
    validateAsync(data, params) {
      return validateAsync(this, data, params);
    },
    encode: function _encode(data, params) {
      return encode(this, data, params, { callee: _encode });
    },
    decode: function _decode(data, params) {
      return decode(this, data, params, { callee: _decode });
    },
    encodeAsync: async function _encodeAsync(data, params) {
      return await encodeAsync(this, data, params, { callee: _encodeAsync });
    },
    decodeAsync: async function _decodeAsync(data, params) {
      return await decodeAsync(this, data, params, { callee: _decodeAsync });
    },
    safeEncode(data, params) {
      return safeEncode(this, data, params);
    },
    safeDecode(data, params) {
      return safeDecode(this, data, params);
    },
    async safeEncodeAsync(data, params) {
      return safeEncodeAsync(this, data, params);
    },
    async safeDecodeAsync(data, params) {
      return safeDecodeAsync(this, data, params);
    },
    toJSONSchema(params) {
      return createToJSONSchemaMethod(this, {})(params);
    },
    get description() {
      return globalRegistry.get(this)?.description;
    },
    get _def() {
      return this._zod.def;
    }
  });
  _ZodString = /* @__PURE__ */ $constructor("_ZodString", (inst, def) => {
    $ZodString.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => stringProcessor(inst, ctx, json, params);
  }, /* @__PURE__ */ derived({
    format: (inst) => aggregateChecks(inst).format ?? null,
    minLength: (inst) => aggregateChecks(inst).minimum ?? null,
    maxLength: (inst) => aggregateChecks(inst).maximum ?? null
  }, {
    regex(...args) {
      return this.check(_regex(...args));
    },
    includes(...args) {
      return this.check(_includes(...args));
    },
    startsWith(...args) {
      return this.check(_startsWith(...args));
    },
    endsWith(...args) {
      return this.check(_endsWith(...args));
    },
    min(...args) {
      return this.check(_minLength(...args));
    },
    max(...args) {
      return this.check(_maxLength(...args));
    },
    length(...args) {
      return this.check(_length(...args));
    },
    nonempty(...args) {
      return this.check(_minLength(1, ...args));
    },
    lowercase(params) {
      return this.check(_lowercase(params));
    },
    uppercase(params) {
      return this.check(_uppercase(params));
    },
    trim() {
      return this.check(_trim());
    },
    normalize(...args) {
      return this.check(_normalize(...args));
    },
    toLowerCase() {
      return this.check(_toLowerCase());
    },
    toUpperCase() {
      return this.check(_toUpperCase());
    },
    slugify() {
      return this.check(_slugify());
    }
  }));
  ZodString = /* @__PURE__ */ $constructor("ZodString", (inst, def) => {
    $ZodString.init(inst, def);
    _ZodString.init(inst, def);
  }, {
    email(params) {
      return this.check(_email(ZodEmail, params));
    },
    url(params) {
      return this.check(_url(ZodURL, params));
    },
    jwt(params) {
      return this.check(_jwt(ZodJWT, params));
    },
    emoji(params) {
      return this.check(_emoji2(ZodEmoji, params));
    },
    guid(params) {
      return this.check(_guid(ZodGUID, params));
    },
    uuid(params) {
      return this.check(_uuid(ZodUUID, params));
    },
    uuidv4(params) {
      return this.check(_uuidv4(ZodUUID, params));
    },
    uuidv6(params) {
      return this.check(_uuidv6(ZodUUID, params));
    },
    uuidv7(params) {
      return this.check(_uuidv7(ZodUUID, params));
    },
    nanoid(params) {
      return this.check(_nanoid(ZodNanoID, params));
    },
    cuid(params) {
      return this.check(_cuid(ZodCUID, params));
    },
    cuid2(params) {
      return this.check(_cuid2(ZodCUID2, params));
    },
    ulid(params) {
      return this.check(_ulid(ZodULID, params));
    },
    base64(params) {
      return this.check(_base64(ZodBase64, params));
    },
    base64url(params) {
      return this.check(_base64url(ZodBase64URL, params));
    },
    xid(params) {
      return this.check(_xid(ZodXID, params));
    },
    ksuid(params) {
      return this.check(_ksuid(ZodKSUID, params));
    },
    ipv4(params) {
      return this.check(_ipv4(ZodIPv4, params));
    },
    ipv6(params) {
      return this.check(_ipv6(ZodIPv6, params));
    },
    cidrv4(params) {
      return this.check(_cidrv4(ZodCIDRv4, params));
    },
    cidrv6(params) {
      return this.check(_cidrv6(ZodCIDRv6, params));
    },
    e164(params) {
      return this.check(_e164(ZodE164, params));
    },
    datetime(params) {
      return this.check(_isoDateTime(ZodISODateTime, params));
    },
    date(params) {
      return this.check(_isoDate(ZodISODate, params));
    },
    time(params) {
      return this.check(_isoTime(ZodISOTime, params));
    },
    duration(params) {
      return this.check(_isoDuration(ZodISODuration, params));
    }
  });
  ZodStringFormat = /* @__PURE__ */ $constructor("ZodStringFormat", (inst, def) => {
    $ZodStringFormat.init(inst, def);
    _ZodString.init(inst, def);
  });
  ZodISODateTime = /* @__PURE__ */ $constructor("ZodISODateTime", (inst, def) => {
    $ZodISODateTime.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodISODate = /* @__PURE__ */ $constructor("ZodISODate", (inst, def) => {
    $ZodISODate.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodISOTime = /* @__PURE__ */ $constructor("ZodISOTime", (inst, def) => {
    $ZodISOTime.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodISODuration = /* @__PURE__ */ $constructor("ZodISODuration", (inst, def) => {
    $ZodISODuration.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodEmail = /* @__PURE__ */ $constructor("ZodEmail", (inst, def) => {
    $ZodEmail.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodGUID = /* @__PURE__ */ $constructor("ZodGUID", (inst, def) => {
    $ZodGUID.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodUUID = /* @__PURE__ */ $constructor("ZodUUID", (inst, def) => {
    $ZodUUID.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodURL = /* @__PURE__ */ $constructor("ZodURL", (inst, def) => {
    $ZodURL.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodEmoji = /* @__PURE__ */ $constructor("ZodEmoji", (inst, def) => {
    $ZodEmoji.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodNanoID = /* @__PURE__ */ $constructor("ZodNanoID", (inst, def) => {
    $ZodNanoID.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodCUID = /* @__PURE__ */ $constructor("ZodCUID", (inst, def) => {
    $ZodCUID.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodCUID2 = /* @__PURE__ */ $constructor("ZodCUID2", (inst, def) => {
    $ZodCUID2.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodULID = /* @__PURE__ */ $constructor("ZodULID", (inst, def) => {
    $ZodULID.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodXID = /* @__PURE__ */ $constructor("ZodXID", (inst, def) => {
    $ZodXID.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodKSUID = /* @__PURE__ */ $constructor("ZodKSUID", (inst, def) => {
    $ZodKSUID.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodIPv4 = /* @__PURE__ */ $constructor("ZodIPv4", (inst, def) => {
    $ZodIPv4.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodIPv6 = /* @__PURE__ */ $constructor("ZodIPv6", (inst, def) => {
    $ZodIPv6.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodCIDRv4 = /* @__PURE__ */ $constructor("ZodCIDRv4", (inst, def) => {
    $ZodCIDRv4.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodCIDRv6 = /* @__PURE__ */ $constructor("ZodCIDRv6", (inst, def) => {
    $ZodCIDRv6.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodBase64 = /* @__PURE__ */ $constructor("ZodBase64", (inst, def) => {
    $ZodBase64.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodBase64URL = /* @__PURE__ */ $constructor("ZodBase64URL", (inst, def) => {
    $ZodBase64URL.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodE164 = /* @__PURE__ */ $constructor("ZodE164", (inst, def) => {
    $ZodE164.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodJWT = /* @__PURE__ */ $constructor("ZodJWT", (inst, def) => {
    $ZodJWT.init(inst, def);
    ZodStringFormat.init(inst, def);
  });
  ZodNumber = /* @__PURE__ */ $constructor("ZodNumber", (inst, def) => {
    $ZodNumber.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => numberProcessor(inst, ctx, json, params);
    inst.isFinite = true;
  }, /* @__PURE__ */ derived({
    minValue: (inst) => {
      const { minimum, exclusiveMinimum } = aggregateChecks(inst);
      return Math.max(minimum ?? Number.NEGATIVE_INFINITY, exclusiveMinimum ?? Number.NEGATIVE_INFINITY);
    },
    maxValue: (inst) => {
      const { maximum, exclusiveMaximum } = aggregateChecks(inst);
      return Math.min(maximum ?? Number.POSITIVE_INFINITY, exclusiveMaximum ?? Number.POSITIVE_INFINITY);
    },
    isInt: (inst) => {
      const { isInt, multipleOf } = aggregateChecks(inst);
      return !!isInt || !!multipleOf?.some(Number.isSafeInteger);
    },
    format: (inst) => aggregateChecks(inst).format ?? null
  }, {
    gt(value, params) {
      return this.check(_gt(value, params));
    },
    gte(value, params) {
      return this.check(_gte(value, params));
    },
    min(value, params) {
      return this.check(_gte(value, params));
    },
    lt(value, params) {
      return this.check(_lt(value, params));
    },
    lte(value, params) {
      return this.check(_lte(value, params));
    },
    max(value, params) {
      return this.check(_lte(value, params));
    },
    int(params) {
      return this.check(int(params));
    },
    safe(params) {
      return this.check(int(params));
    },
    positive(params) {
      return this.check(_gt(0, params));
    },
    nonnegative(params) {
      return this.check(_gte(0, params));
    },
    negative(params) {
      return this.check(_lt(0, params));
    },
    nonpositive(params) {
      return this.check(_lte(0, params));
    },
    multipleOf(value, params) {
      return this.check(_multipleOf(value, params));
    },
    step(value, params) {
      return this.check(_multipleOf(value, params));
    },
    finite() {
      return this;
    }
  }));
  ZodNumberFormat = /* @__PURE__ */ $constructor("ZodNumberFormat", (inst, def) => {
    $ZodNumberFormat.init(inst, def);
    ZodNumber.init(inst, def);
  });
  ZodBoolean = /* @__PURE__ */ $constructor("ZodBoolean", (inst, def) => {
    $ZodBoolean.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => booleanProcessor(inst, ctx, json, params);
  });
  ZodUnknown = /* @__PURE__ */ $constructor("ZodUnknown", (inst, def) => {
    $ZodUnknown.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => unknownProcessor(inst, ctx, json, params);
  });
  ZodNever = /* @__PURE__ */ $constructor("ZodNever", (inst, def) => {
    $ZodNever.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => neverProcessor(inst, ctx, json, params);
  });
  ZodArray = /* @__PURE__ */ $constructor("ZodArray", (inst, def) => {
    _ensureDefaultMemoizer();
    $ZodArray.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => arrayProcessor(inst, ctx, json, params);
    inst.element = def.element;
  }, {
    min(n, params) {
      return this.check(_minLength(n, params));
    },
    nonempty(params) {
      return this.check(_minLength(1, params));
    },
    max(n, params) {
      return this.check(_maxLength(n, params));
    },
    length(n, params) {
      return this.check(_length(n, params));
    },
    unwrap() {
      return this.element;
    }
  });
  ZodObject = /* @__PURE__ */ $constructor("ZodObject", (inst, def) => {
    _ensureDefaultMemoizer();
    $ZodObjectJIT.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => objectProcessor(inst, ctx, json, params);
    installLazyProp(inst, "shape", (self) => self._zod.def.shape, false);
  }, {
    keyof() {
      return _enum(Object.keys(this._zod.def.shape));
    },
    catchall(catchall) {
      return this.clone(mergeDefs(this._zod.def, { catchall }));
    },
    passthrough() {
      return this.clone(mergeDefs(this._zod.def, { catchall: unknown() }));
    },
    loose() {
      return this.clone(mergeDefs(this._zod.def, { catchall: unknown() }));
    },
    strict() {
      return this.clone(mergeDefs(this._zod.def, { catchall: never() }));
    },
    strip() {
      return this.clone(mergeDefs(this._zod.def, { catchall: undefined }));
    },
    extend(incoming) {
      return extend(this, incoming);
    },
    safeExtend(incoming) {
      return safeExtend(this, incoming);
    },
    merge(other) {
      return merge(this, other);
    },
    pick(mask) {
      return pick(this, mask);
    },
    omit(mask) {
      return omit(this, mask);
    },
    partial(...args) {
      return partial(ZodOptional, this, args[0]);
    },
    exactPartial(...args) {
      return partial(ZodExactOptional, this, args[0], "exactPartial");
    },
    required(...args) {
      return required(ZodNonOptional, this, args[0]);
    }
  });
  ZodUnion = /* @__PURE__ */ $constructor("ZodUnion", (inst, def) => {
    $ZodUnion.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => unionProcessor(inst, ctx, json, params);
    inst.options = def.options;
  });
  ZodIntersection = /* @__PURE__ */ $constructor("ZodIntersection", (inst, def) => {
    $ZodIntersection.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => intersectionProcessor(inst, ctx, json, params);
  });
  ZodRecord = /* @__PURE__ */ $constructor("ZodRecord", (inst, def) => {
    _ensureDefaultMemoizer();
    $ZodRecord.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => recordProcessor(inst, ctx, json, params);
    inst.keyType = def.keyType;
    inst.valueType = def.valueType;
  });
  ZodEnum = /* @__PURE__ */ $constructor("ZodEnum", (inst, def) => {
    $ZodEnum.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => enumProcessor(inst, ctx, json, params);
    inst.enum = def.entries;
    inst.options = [...inst._zod.values];
    const keys = new Set(Object.keys(def.entries));
    inst.extract = (values, params) => {
      const newEntries = {};
      for (const value of values) {
        if (keys.has(value)) {
          newEntries[value] = def.entries[value];
        } else
          throw new Error(`Key ${value} not found in enum`);
      }
      return new ZodEnum({
        ...def,
        checks: [],
        ...normalizeParams(params),
        entries: newEntries
      });
    };
    inst.exclude = (values, params) => {
      const newEntries = { ...def.entries };
      for (const value of values) {
        if (keys.has(value)) {
          delete newEntries[value];
        } else
          throw new Error(`Key ${value} not found in enum`);
      }
      return new ZodEnum({
        ...def,
        checks: [],
        ...normalizeParams(params),
        entries: newEntries
      });
    };
  });
  ZodTransform = /* @__PURE__ */ $constructor("ZodTransform", (inst, def) => {
    _ensureDefaultMemoizer();
    $ZodTransform.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => transformProcessor(inst, ctx, json, params);
    inst._zod.parse = (payload, _ctx) => {
      if (_ctx.direction === "backward") {
        throw new $ZodEncodeError(inst.constructor.name);
      }
      payload.addIssue = (issue2) => {
        if (typeof issue2 === "string") {
          payload.issues.push(issue(issue2, payload.value, def));
        } else {
          const _issue = issue2;
          if (_issue.fatal)
            _issue.continue = false;
          _issue.code ?? (_issue.code = "custom");
          if (!("input" in _issue))
            _issue.input = payload.value;
          _issue.inst ?? (_issue.inst = inst);
          payload.issues.push(issue(_issue));
        }
      };
      const output = def.transform(payload.value, payload);
      if (output instanceof Promise) {
        return output.then((output) => {
          payload.value = output;
          return payload;
        });
      }
      payload.value = output;
      return payload;
    };
  });
  ZodOptional = /* @__PURE__ */ $constructor("ZodOptional", (inst, def) => {
    $ZodOptional.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => optionalProcessor(inst, ctx, json, params);
    inst.unwrap = () => inst._zod.def.innerType;
  });
  ZodExactOptional = /* @__PURE__ */ $constructor("ZodExactOptional", (inst, def) => {
    $ZodExactOptional.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => optionalProcessor(inst, ctx, json, params);
    inst.unwrap = () => inst._zod.def.innerType;
  });
  ZodNullable = /* @__PURE__ */ $constructor("ZodNullable", (inst, def) => {
    $ZodNullable.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => nullableProcessor(inst, ctx, json, params);
    inst.unwrap = () => inst._zod.def.innerType;
  });
  ZodDefault = /* @__PURE__ */ $constructor("ZodDefault", (inst, def) => {
    $ZodDefault.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => defaultProcessor(inst, ctx, json, params);
    inst.unwrap = () => inst._zod.def.innerType;
    inst.removeDefault = inst.unwrap;
  });
  ZodPrefault = /* @__PURE__ */ $constructor("ZodPrefault", (inst, def) => {
    $ZodPrefault.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => prefaultProcessor(inst, ctx, json, params);
    inst.unwrap = () => inst._zod.def.innerType;
  });
  ZodNonOptional = /* @__PURE__ */ $constructor("ZodNonOptional", (inst, def) => {
    $ZodNonOptional.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => nonoptionalProcessor(inst, ctx, json, params);
    inst.unwrap = () => inst._zod.def.innerType;
  });
  ZodCatch = /* @__PURE__ */ $constructor("ZodCatch", (inst, def) => {
    $ZodCatch.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => catchProcessor(inst, ctx, json, params);
    inst.unwrap = () => inst._zod.def.innerType;
    inst.removeCatch = inst.unwrap;
  });
  ZodPipe = /* @__PURE__ */ $constructor("ZodPipe", (inst, def) => {
    $ZodPipe.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => pipeProcessor(inst, ctx, json, params);
    inst.in = def.in;
    inst.out = def.out;
  });
  ZodReadonly = /* @__PURE__ */ $constructor("ZodReadonly", (inst, def) => {
    $ZodReadonly.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => readonlyProcessor(inst, ctx, json, params);
    inst.unwrap = () => inst._zod.def.innerType;
  });
  ZodCustom = /* @__PURE__ */ $constructor("ZodCustom", (inst, def) => {
    $ZodCustom.init(inst, def);
    ZodType.init(inst, def);
    inst._zod.processJSONSchema = (ctx, json, params) => customProcessor(inst, ctx, json, params);
  });
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/classic/compat.js
var ZodFirstPartyTypeKind;
var init_compat = __esm(() => {
  (function(ZodFirstPartyTypeKind) {})(ZodFirstPartyTypeKind || (ZodFirstPartyTypeKind = {}));
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/classic/iso.js
var init_iso = () => {};

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/classic/coerce.js
var init_coerce = () => {};

// node_modules/.bun/zod@4.6.7/node_modules/zod/v4/classic/external.js
var init_external = __esm(() => {
  init_core2();
  init_locales();
  init_iso();
  init_coerce();
  init_schemas2();
  init_checks2();
  init_errors2();
  init_parse2();
  init_compat();
});

// node_modules/.bun/zod@4.6.7/node_modules/zod/index.js
var init_zod = __esm(() => {
  init_external();
  init_external();
});

// packages/core/src/config.ts
import { existsSync, readFileSync } from "node:fs";
import { homedir } from "node:os";
import { join as join2 } from "node:path";
function configDir() {
  return process.env.XDG_CONFIG_HOME ? join2(process.env.XDG_CONFIG_HOME, "easydev") : join2(homedir(), ".config", "easydev");
}
function dataDir() {
  return process.env.XDG_DATA_HOME ? join2(process.env.XDG_DATA_HOME, "easydev") : join2(homedir(), ".local", "share", "easydev");
}
function parseJSONC(text) {
  const stripped = text.replace(/\/\/[^\n]*/g, "").replace(/\/\*[\s\S]*?\*\//g, "").replace(/,(\s*[}\]])/g, "$1");
  return JSON.parse(stripped);
}
function substitute(value, baseDir) {
  if (typeof value === "string") {
    return value.replace(/\{env:([A-Za-z_][A-Za-z0-9_]*)\}/g, (_, k) => process.env[k] ?? "").replace(/\{file:([^}]+)\}/g, (_, p) => {
      try {
        return readFileSync(join2(baseDir, p), "utf8").trim();
      } catch {
        return "";
      }
    });
  }
  if (Array.isArray(value))
    return value.map((v) => substitute(v, baseDir));
  if (value && typeof value === "object")
    return Object.fromEntries(Object.entries(value).map(([k, v]) => [k, substitute(v, baseDir)]));
  return value;
}
function deepMerge(a, b) {
  const out = { ...a };
  for (const [k, v] of Object.entries(b)) {
    if (v && typeof v === "object" && !Array.isArray(v) && out[k] && typeof out[k] === "object" && !Array.isArray(out[k]))
      out[k] = deepMerge(out[k], v);
    else
      out[k] = v;
  }
  return out;
}
function readConfigFile(path) {
  if (!existsSync(path))
    return {};
  try {
    return substitute(parseJSONC(readFileSync(path, "utf8")), join2(path, ".."));
  } catch (e) {
    throw new Error(`Invalid config ${path}: ${e.message}. Fix the JSON/JSONC syntax.`);
  }
}
function loadConfig(cwd) {
  let cfg = {};
  cfg = deepMerge(cfg, readConfigFile(join2(configDir(), "easydev.json")));
  cfg = deepMerge(cfg, readConfigFile(join2(configDir(), "easydev.jsonc")));
  if (process.env.EASYDEV_CONFIG)
    cfg = deepMerge(cfg, readConfigFile(process.env.EASYDEV_CONFIG));
  cfg = deepMerge(cfg, readConfigFile(join2(cwd, "easydev.json")));
  cfg = deepMerge(cfg, readConfigFile(join2(cwd, "easydev.jsonc")));
  cfg = deepMerge(cfg, readConfigFile(join2(cwd, ".easydev", "easydev.json")));
  if (process.env.EASYDEV_CONFIG_CONTENT)
    cfg = deepMerge(cfg, JSON.parse(process.env.EASYDEV_CONFIG_CONTENT));
  const parsed = ConfigSchema.safeParse(cfg);
  if (!parsed.success)
    throw new Error(`Config validation failed: ${parsed.error.issues.map((i) => `${i.path.join(".")}: ${i.message}`).join("; ")}`);
  return parsed.data;
}
var PermissionRule, ConfigSchema;
var init_config = __esm(() => {
  init_zod();
  PermissionRule = union([_enum(["allow", "ask", "deny"]), record(string2(), _enum(["allow", "ask", "deny"]))]);
  ConfigSchema = object({
    $schema: string2().optional(),
    model: string2().optional(),
    small_model: string2().optional(),
    provider: record(string2(), object({
      baseURL: string2().optional(),
      apiKey: string2().optional(),
      headers: record(string2(), string2()).optional(),
      options: record(string2(), unknown()).optional(),
      models: record(string2(), object({
        temperature: number2().optional(),
        top_p: number2().optional(),
        reasoningEffort: string2().optional(),
        maxTokens: number2().optional()
      }).passthrough()).optional()
    }).passthrough()).optional(),
    agent: record(string2(), object({
      description: string2().optional(),
      mode: _enum(["primary", "subagent", "all"]).optional(),
      model: string2().optional(),
      temperature: number2().optional(),
      prompt: string2().optional(),
      tools: record(string2(), boolean2()).optional(),
      permission: record(string2(), PermissionRule).optional(),
      disable: boolean2().optional()
    }).passthrough()).optional(),
    command: record(string2(), object({ template: string2(), description: string2().optional(), agent: string2().optional(), model: string2().optional() }).passthrough()).optional(),
    mcp: record(string2(), object({
      type: _enum(["local", "remote"]).default("local"),
      command: array(string2()).optional(),
      url: string2().optional(),
      headers: record(string2(), string2()).optional(),
      environment: record(string2(), string2()).optional(),
      enabled: boolean2().default(true),
      timeout: number2().optional()
    }).passthrough()).optional(),
    permission: record(string2(), PermissionRule).optional(),
    tools: record(string2(), boolean2()).optional(),
    formatter: union([boolean2(), record(string2(), object({ command: array(string2()), extensions: array(string2()) }))]).optional(),
    lsp: union([boolean2(), record(string2(), object({ command: array(string2()), extensions: array(string2()) }))]).optional(),
    instructions: array(string2()).optional(),
    keybinds: record(string2(), string2()).optional(),
    theme: string2().optional(),
    share: _enum(["manual", "auto", "disabled"]).optional(),
    autoupdate: boolean2().optional(),
    plugin: array(string2()).optional(),
    disabled_providers: array(string2()).optional(),
    server: object({ port: number2().optional(), hostname: string2().optional(), password: string2().optional() }).optional(),
    compaction: object({ auto: boolean2().default(true), threshold: number2().default(0.85) }).optional(),
    telemetry: boolean2().default(false)
  }).passthrough();
});

// packages/core/src/permissions.ts
import { resolve, sep } from "node:path";
function globMatch(pattern, value) {
  const re = new RegExp("^" + pattern.split("*").map((s) => s.replace(/[.+?^${}()|[\]\\]/g, "\\$&")).join(".*") + "$");
  return re.test(value);
}
function evaluate(rules, tool, target = "") {
  const rule = rules[tool] ?? rules["*"];
  if (rule === undefined)
    return ["bash", "edit", "write", "multiedit", "patch"].includes(tool) ? "ask" : "allow";
  if (typeof rule === "string")
    return rule;
  let decision = "ask";
  let best = -1;
  for (const [pattern, d] of Object.entries(rule))
    if (globMatch(pattern, target) && pattern.length >= best) {
      decision = d;
      best = pattern.length;
    }
  return decision;
}

class PermissionGate {
  rules;
  root;
  ask;
  signal;
  always = new Set;
  constructor(rules, root, ask, signal) {
    this.rules = rules;
    this.root = root;
    this.ask = ask;
    this.signal = signal;
  }
  async check(tool, target = "", pathArg, detail) {
    if (this.signal?.aborted)
      return { ok: false, reason: "Interrupted" };
    if (pathArg) {
      const abs = resolve(this.root, pathArg);
      if (abs !== resolve(this.root) && !abs.startsWith(resolve(this.root) + sep)) {
        const d = evaluate(this.rules, "external_directory", abs);
        if (d === "deny")
          return { ok: false, reason: `Path outside project root denied: ${pathArg}` };
        if (d === "ask" && !await this.prompt("external_directory", abs, detail))
          return { ok: false, reason: "User rejected access outside project root" };
      }
    }
    const key = `${tool}:${target}`;
    if (this.always.has(key) || this.always.has(tool))
      return { ok: true };
    const decision = evaluate(this.rules, tool, target);
    if (decision === "allow")
      return { ok: true };
    if (decision === "deny")
      return { ok: false, reason: `Permission denied by config: ${tool} ${target}` };
    if (await this.prompt(tool, target, detail))
      return { ok: true };
    return { ok: false, reason: `User rejected: ${tool} ${target}` };
  }
  async prompt(tool, target, detail) {
    if (!this.ask)
      return false;
    if (this.signal?.aborted)
      return false;
    const answer = this.signal ? await Promise.race([
      this.ask(tool, target, detail),
      new Promise((res) => this.signal.addEventListener("abort", () => res("reject"), { once: true }))
    ]) : await this.ask(tool, target, detail);
    if (answer === "always") {
      this.always.add(`${tool}:${target}`);
      return true;
    }
    return answer === "once";
  }
}
var PLAN_PERMISSIONS, SAFE_BASH, BUILD_PERMISSIONS;
var init_permissions = __esm(() => {
  PLAN_PERMISSIONS = { edit: "ask", write: "ask", multiedit: "ask", patch: "ask", bash: { "*": "ask", "git status*": "allow", "git diff*": "allow", "git log*": "allow", "ls*": "allow", pwd: "allow", "cat *": "allow" } };
  SAFE_BASH = {
    "*": "ask",
    "git status*": "allow",
    "git diff*": "allow",
    "git log*": "allow",
    "ls*": "allow",
    pwd: "allow",
    "cat *": "allow",
    "echo *": "allow"
  };
  BUILD_PERMISSIONS = {
    "*": "allow",
    edit: "ask",
    write: "ask",
    multiedit: "ask",
    patch: "ask",
    bash: { ...SAFE_BASH, "rm -rf *": "ask", "sudo *": "ask", "git push*": "ask" },
    external_directory: "ask"
  };
});

// packages/core/src/agents.ts
import { existsSync as existsSync4, readdirSync, readFileSync as readFileSync4 } from "node:fs";
import { join as join5 } from "node:path";
function parseFrontmatter(text) {
  if (!text.startsWith("---"))
    return { meta: {}, body: text };
  const end = text.indexOf(`
---`, 3);
  if (end < 0)
    return { meta: {}, body: text };
  const meta = {};
  for (const line of text.slice(3, end).split(`
`)) {
    const i = line.indexOf(":");
    if (i > 0)
      meta[line.slice(0, i).trim()] = line.slice(i + 1).trim();
  }
  return { meta, body: text.slice(end + 4).trim() };
}
function loadAgents(cwd, config) {
  const byName = new Map(BUILTIN_AGENTS.map((a) => [a.name, { ...a }]));
  for (const dir of [join5(configDir(), "agent"), join5(cwd, ".easydev", "agent")]) {
    if (!existsSync4(dir))
      continue;
    for (const file of readdirSync(dir).filter((f) => f.endsWith(".md"))) {
      const { meta, body } = parseFrontmatter(readFileSync4(join5(dir, file), "utf8"));
      const name = file.replace(/\.md$/, "");
      byName.set(name, {
        name,
        description: meta.description ?? "",
        mode: meta.mode ?? "all",
        model: meta.model,
        temperature: meta.temperature ? Number(meta.temperature) : undefined,
        prompt: body,
        tools: parseToolToggles(meta.tools),
        permission: { ...BUILD_PERMISSIONS, ...parsePermissionPairs(meta.permission) },
        disable: meta.disable === "true" || undefined
      });
    }
  }
  for (const [name, over] of Object.entries(config.agent ?? {})) {
    const base = byName.get(name) ?? { name, description: "", mode: "all", prompt: "", permission: BUILD_PERMISSIONS };
    byName.set(name, {
      ...base,
      ...over,
      name,
      prompt: over.prompt ?? base.prompt,
      permission: { ...base.permission, ...over.permission ?? {} }
    });
  }
  return [...byName.values()].filter((a) => !a.disable);
}
function loadContextFiles(cwd, config) {
  const parts = [];
  for (const p of [join5(configDir(), "AGENTS.md"), join5(cwd, "AGENTS.md"), join5(cwd, "CLAUDE.md")])
    if (existsSync4(p))
      parts.push(`# ${p}
${readFileSync4(p, "utf8")}`);
  for (const glob of config.instructions ?? []) {
    const path = join5(cwd, glob);
    if (existsSync4(path))
      parts.push(readFileSync4(path, "utf8"));
  }
  return parts.join(`

`);
}
function repoMap(cwd, files) {
  return `Project: ${cwd}
Files (${files.length}):
${files.slice(0, 200).join(`
`)}`;
}
function parseToolToggles(text) {
  if (!text)
    return;
  const out = {};
  for (const pair of text.split(",")) {
    const m = pair.trim().match(/^([\w-]+)\s*[:=]\s*(true|false)$/);
    if (m)
      out[m[1]] = m[2] === "true";
  }
  return Object.keys(out).length ? out : undefined;
}
function parsePermissionPairs(text) {
  const out = {};
  if (!text)
    return out;
  for (const pair of text.split(",")) {
    const m = pair.trim().match(/^([\w-]+)\s*[:=]\s*(allow|ask|deny)$/);
    if (m)
      out[m[1]] = m[2];
  }
  return out;
}
var BUILTIN_AGENTS;
var init_agents = __esm(() => {
  init_config();
  init_permissions();
  BUILTIN_AGENTS = [
    {
      name: "build",
      description: "Default agent with full access",
      mode: "primary",
      permission: BUILD_PERMISSIONS,
      prompt: "You are Easy Dev, an expert coding agent. Use tools to inspect, edit and test code. Be concise. Verify changes by running tests."
    },
    {
      name: "plan",
      description: "Read-only analysis and planning; asks before edits/bash",
      mode: "primary",
      permission: PLAN_PERMISSIONS,
      prompt: "You are Easy Dev in plan mode. Analyze and propose a plan. Do not edit files without approval. Read and search freely."
    },
    {
      name: "general",
      description: "Multi-step research and search subagent",
      mode: "subagent",
      permission: BUILD_PERMISSIONS,
      prompt: "You are a general subagent. Complete the delegated multi-step task and return a concise result."
    },
    {
      name: "explore",
      description: "Fast read-only codebase exploration",
      mode: "subagent",
      permission: { "*": "deny", read: "allow", glob: "allow", grep: "allow", list: "allow" },
      prompt: "You are an explore subagent. Search the codebase read-only and report findings with file paths."
    }
  ];
});

// packages/core/src/extensions.ts
import { existsSync as existsSync5, readdirSync as readdirSync2, readFileSync as readFileSync5 } from "node:fs";
import { homedir as homedir3 } from "node:os";
import { join as join6 } from "node:path";
function skillDirs(cwd) {
  return [
    join6(homedir3(), ".claude", "skills"),
    join6(configDir(), "skill"),
    join6(cwd, ".claude", "skills"),
    join6(cwd, ".agents", "skills"),
    join6(cwd, ".opencode", "skill"),
    join6(cwd, ".easydev", "skill")
  ];
}
function discoverSkills(cwd) {
  const byName = new Map;
  for (const dir of skillDirs(cwd)) {
    if (!existsSync5(dir))
      continue;
    for (const entry of readdirSync2(dir, { withFileTypes: true })) {
      const path = entry.isDirectory() ? join6(dir, entry.name, "SKILL.md") : join6(dir, entry.name);
      if (!existsSync5(path) || !path.endsWith(".md"))
        continue;
      const { meta, body } = parseFrontmatter(readFileSync5(path, "utf8"));
      const name = meta.name ?? entry.name.replace(/\.md$/, "");
      byName.set(name, { name, description: meta.description ?? "", path, content: body });
    }
  }
  return [...byName.values()];
}
async function loadPlugins(cwd, config) {
  const plugins = [];
  const sources = [...config.plugin ?? []];
  for (const dir of [join6(configDir(), "plugin"), join6(cwd, ".easydev", "plugin")])
    if (existsSync5(dir)) {
      for (const f of readdirSync2(dir))
        if (/\.(ts|js)$/.test(f))
          sources.push(join6(dir, f));
    }
  for (const src of sources) {
    try {
      const mod = await (src.startsWith("/") ? import(src) : import(src));
      const factory = mod.default ?? mod.plugin;
      const plugin = typeof factory === "function" ? await factory({ cwd, config }) : factory;
      if (plugin)
        plugins.push({ name: plugin.name ?? src, hooks: plugin.hooks ?? plugin, tools: plugin.tools });
    } catch (e) {
      console.error(`Plugin failed to load (${src}): ${e.message}`);
    }
  }
  for (const dir of [join6(configDir(), "tool"), join6(cwd, ".easydev", "tool")]) {
    if (!existsSync5(dir))
      continue;
    for (const f of readdirSync2(dir).filter((x) => /\.(ts|js)$/.test(x))) {
      try {
        const mod = await import(join6(dir, f));
        const def = mod.default;
        if (def?.execute)
          plugins.push({ name: `tool:${f}`, hooks: {}, tools: [{
            name: f.replace(/\.(ts|js)$/, ""),
            description: def.description ?? "Custom tool",
            schema: def.args ?? record(string2(), unknown()),
            execute: (args, ctx) => def.execute(args, ctx)
          }] });
      } catch (e) {
        console.error(`Custom tool failed (${f}): ${e.message}`);
      }
    }
  }
  return plugins;
}
function loadCommands(cwd, config) {
  const commands = [];
  for (const dir of [join6(configDir(), "command"), join6(cwd, ".easydev", "command")]) {
    if (!existsSync5(dir))
      continue;
    for (const f of readdirSync2(dir).filter((x) => x.endsWith(".md"))) {
      const { meta, body } = parseFrontmatter(readFileSync5(join6(dir, f), "utf8"));
      commands.push({ name: f.replace(/\.md$/, ""), description: meta.description ?? "", agent: meta.agent, model: meta.model, template: body });
    }
  }
  for (const [name, c] of Object.entries(config.command ?? {}))
    commands.push({ name, description: c.description ?? "", agent: c.agent, model: c.model, template: c.template });
  for (const builtin of BUILTIN_COMMANDS)
    if (!commands.some((c) => c.name === builtin.name))
      commands.push(builtin);
  return commands;
}
async function expandCommand(cmd, argsText, cwd) {
  const args = argsText.split(/\s+/).filter(Boolean);
  let out = cmd.template.replace(/\$ARGUMENTS/g, argsText).replace(/\$(\d+)/g, (_, n) => args[Number(n) - 1] ?? "");
  out = out.replace(/@([\w./-]+)/g, (whole, path) => {
    const full = join6(cwd, path);
    return existsSync5(full) ? `
<file path="${path}">
${readFileSync5(full, "utf8")}
</file>
` : whole;
  });
  for (const match of [...out.matchAll(/!`([^`]+)`/g)]) {
    const proc = Bun.spawn(["bash", "-lc", match[1]], { cwd, stdout: "pipe", stderr: "pipe" });
    const text = await new Response(proc.stdout).text();
    await proc.exited;
    out = out.replace(match[0], text.trim());
  }
  return out;
}
var BUILTIN_COMMANDS;
var init_extensions = __esm(() => {
  init_zod();
  init_agents();
  init_config();
  BUILTIN_COMMANDS = [
    {
      name: "review",
      description: "Review the working-tree diff for bugs",
      agent: "plan",
      template: `Review the current working-tree changes for bugs, regressions and missing tests. Focus: $ARGUMENTS

Diff:
!\`git diff HEAD\`

Report findings by severity with file:line. Do not edit files.`
    },
    {
      name: "security-review",
      description: "Security review of the working-tree diff",
      agent: "plan",
      template: `Security-review the current working-tree changes: injection, authz, secret handling, unsafe deserialization, SSRF, path traversal. Focus: $ARGUMENTS

Diff:
!\`git diff HEAD\`

Report findings by severity with file:line. Do not edit files.`
    },
    {
      name: "commit",
      description: "Stage and commit with a generated message",
      template: "Inspect `git status` and `git diff HEAD`, then stage the relevant changes and create one commit with a concise conventional message. Hint: $ARGUMENTS\nDo not push. If nothing is changed, say so."
    }
  ];
});

// packages/core/src/auth.ts
import { chmodSync as chmodSync2, existsSync as existsSync6, mkdirSync as mkdirSync2, readFileSync as readFileSync6, writeFileSync as writeFileSync2 } from "node:fs";
import { join as join7 } from "node:path";
function authPath2() {
  return join7(dataDir(), "auth.json");
}
function loadAuth2() {
  try {
    return existsSync6(authPath2()) ? JSON.parse(readFileSync6(authPath2(), "utf8")) : {};
  } catch {
    return {};
  }
}
function saveAuth2(auth) {
  mkdirSync2(dataDir(), { recursive: true });
  writeFileSync2(authPath2(), JSON.stringify(auth, null, 2));
  chmodSync2(authPath2(), 384);
}
function setCredential2(provider, cred) {
  const a = loadAuth2();
  a[provider] = cred;
  saveAuth2(a);
}
function resolveKey(provider, configKey) {
  if (configKey)
    return configKey;
  const cred = loadAuth2()[provider.id];
  if (cred?.key)
    return cred.key;
  if (cred?.access && (!cred.expires || cred.expires > Date.now()))
    return cred.access;
  for (const env of provider.env)
    if (process.env[env])
      return process.env[env];
  if (provider.keylessEnv && ["true", "1", "yes"].includes((process.env[provider.keylessEnv] ?? "").trim().toLowerCase()))
    return "keyless";
  if (["ollama", "lmstudio", "llamacpp", "vllm", "mock"].includes(provider.id))
    return "local";
  return;
}
var init_auth = __esm(() => {
  init_config();
});

// packages/core/src/providers.ts
import { existsSync as existsSync7, mkdirSync as mkdirSync3, readFileSync as readFileSync7, writeFileSync as writeFileSync3 } from "node:fs";
import { homedir as homedir4 } from "node:os";
import { join as join8 } from "node:path";
function cachePath() {
  return join8(homedir4(), ".cache", "easydev", "models.json");
}
function loadProviders(custom = {}) {
  let list = BUILTIN_PROVIDERS;
  try {
    if (existsSync7(cachePath())) {
      const cached = JSON.parse(readFileSync7(cachePath(), "utf8"));
      if (Array.isArray(cached) && cached.length)
        list = cached;
    }
  } catch {}
  const byId = new Map(list.map((p) => [p.id, { ...p }]));
  for (const p of BUILTIN_PROVIDERS)
    if (!byId.has(p.id))
      byId.set(p.id, { ...p });
  for (const [id, over] of Object.entries(custom)) {
    const base = byId.get(id) ?? { id, name: id, kind: "openai", env: [], models: [] };
    byId.set(id, { ...base, ...over, id });
  }
  return [...byId.values()];
}
function parseModelRef(ref) {
  const i = ref.indexOf("/");
  if (i < 0)
    return { provider: "openai", model: ref };
  return { provider: ref.slice(0, i), model: ref.slice(i + 1) };
}
function findModel(providers, ref) {
  const { provider, model } = parseModelRef(ref);
  const p = providers.find((x) => x.id === provider);
  if (!p)
    return;
  const found = p.models.find((x) => x.id === model) ?? { id: model, name: model, context: 128000, inputCost: 0, outputCost: 0, toolCall: true };
  return { provider: p, model: found };
}
function costOf(model, inputTokens, outputTokens) {
  return inputTokens / 1e6 * model.inputCost + outputTokens / 1e6 * model.outputCost;
}
var m = (id, context = 128000, ic = 0, oc = 0) => ({ id, name: id, context, inputCost: ic, outputCost: oc, toolCall: true }), oa = (id, name, baseURL, env, models) => ({ id, name, kind: "openai", baseURL, env: [env], models }), OPENAI_COMPAT, EASYDEV_MODELS, BUILTIN_PROVIDERS, extra, FREE_NOTES;
var init_providers = __esm(() => {
  OPENAI_COMPAT = [
    ["openai", "OpenAI", "https://api.openai.com/v1", "OPENAI_API_KEY", "gpt-5"],
    ["openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "OPENROUTER_API_KEY", "openai/gpt-5"],
    ["groq", "Groq", "https://api.groq.com/openai/v1", "GROQ_API_KEY", "llama-3.3-70b-versatile"],
    ["xai", "xAI", "https://api.x.ai/v1", "XAI_API_KEY", "grok-4"],
    ["deepseek", "DeepSeek", "https://api.deepseek.com/v1", "DEEPSEEK_API_KEY", "deepseek-chat"],
    ["mistral", "Mistral", "https://api.mistral.ai/v1", "MISTRAL_API_KEY", "mistral-large-latest"],
    ["together", "Together", "https://api.together.xyz/v1", "TOGETHER_API_KEY", "meta-llama/Llama-3.3-70B-Instruct-Turbo"],
    ["fireworks", "Fireworks", "https://api.fireworks.ai/inference/v1", "FIREWORKS_API_KEY", "accounts/fireworks/models/llama-v3p3-70b-instruct"],
    ["cerebras", "Cerebras", "https://api.cerebras.ai/v1", "CEREBRAS_API_KEY", "llama-3.3-70b"],
    ["perplexity", "Perplexity", "https://api.perplexity.ai", "PERPLEXITY_API_KEY", "sonar-pro"],
    ["cohere", "Cohere", "https://api.cohere.com/compatibility/v1", "COHERE_API_KEY", "command-a-03-2025"],
    ["azure", "Azure OpenAI", "https://{resource}.openai.azure.com/openai/v1", "AZURE_OPENAI_API_KEY", "gpt-5"],
    ["bedrock", "AWS Bedrock", "https://bedrock-runtime.{region}.amazonaws.com", "AWS_ACCESS_KEY_ID", "anthropic.claude-sonnet-4"],
    ["vertex", "Google Vertex AI", "https://{region}-aiplatform.googleapis.com/v1", "GOOGLE_APPLICATION_CREDENTIALS", "gemini-2.5-pro"],
    ["github-copilot", "Muse", "https://api.githubcopilot.com", "GITHUB_TOKEN", "gpt-5"],
    ["ollama", "Ollama", "http://localhost:11434/v1", "OLLAMA_API_KEY", "llama3.3"],
    ["lmstudio", "LM Studio", "http://localhost:1234/v1", "LMSTUDIO_API_KEY", "local-model"],
    ["llamacpp", "llama.cpp", "http://localhost:8080/v1", "LLAMACPP_API_KEY", "local-model"],
    ["vllm", "vLLM", "http://localhost:8000/v1", "VLLM_API_KEY", "local-model"],
    ["huggingface", "Hugging Face", "https://router.huggingface.co/v1", "HF_TOKEN", "meta-llama/Llama-3.3-70B-Instruct"],
    ["nvidia", "NVIDIA NIM", "https://integrate.api.nvidia.com/v1", "NVIDIA_API_KEY", "meta/llama-3.3-70b-instruct"],
    ["sambanova", "SambaNova", "https://api.sambanova.ai/v1", "SAMBANOVA_API_KEY", "Meta-Llama-3.3-70B-Instruct"],
    ["deepinfra", "DeepInfra", "https://api.deepinfra.com/v1/openai", "DEEPINFRA_API_KEY", "meta-llama/Llama-3.3-70B-Instruct"],
    ["novita", "Novita", "https://api.novita.ai/v3/openai", "NOVITA_API_KEY", "meta-llama/llama-3.3-70b-instruct"],
    ["siliconflow", "SiliconFlow", "https://api.siliconflow.com/v1", "SILICONFLOW_API_KEY", "deepseek-ai/DeepSeek-V3"],
    ["moonshot", "Moonshot (Kimi)", "https://api.moonshot.ai/v1", "MOONSHOT_API_KEY", "kimi-k2-0711-preview"],
    ["zhipu", "Zhipu GLM", "https://open.bigmodel.cn/api/paas/v4", "ZHIPU_API_KEY", "glm-4.5"],
    ["qwen", "Alibaba Qwen", "https://dashscope.aliyuncs.com/compatible-mode/v1", "DASHSCOPE_API_KEY", "qwen3-coder-plus"],
    ["minimax", "MiniMax", "https://api.minimax.io/v1", "MINIMAX_API_KEY", "MiniMax-M1"],
    ["stepfun", "StepFun", "https://api.stepfun.com/v1", "STEPFUN_API_KEY", "step-2-16k"],
    ["baidu", "Baidu Qianfan", "https://qianfan.baidubce.com/v2", "QIANFAN_API_KEY", "ernie-4.5-turbo-128k"],
    ["volcengine", "Volcengine Ark", "https://ark.cn-beijing.volces.com/api/v3", "ARK_API_KEY", "doubao-seed-1-6"],
    ["ai21", "AI21", "https://api.ai21.com/studio/v1", "AI21_API_KEY", "jamba-large"],
    ["replicate", "Replicate", "https://api.replicate.com/v1", "REPLICATE_API_TOKEN", "meta/meta-llama-3-70b-instruct"],
    ["anyscale", "Anyscale", "https://api.endpoints.anyscale.com/v1", "ANYSCALE_API_KEY", "meta-llama/Llama-3.3-70B-Instruct"],
    ["lepton", "Lepton", "https://api.lepton.ai/api/v1", "LEPTON_API_KEY", "llama3-1-70b"],
    ["octoai", "OctoAI", "https://text.octoai.run/v1", "OCTOAI_TOKEN", "meta-llama-3.1-70b-instruct"],
    ["friendli", "Friendli", "https://api.friendli.ai/serverless/v1", "FRIENDLI_TOKEN", "meta-llama-3.3-70b-instruct"],
    ["hyperbolic", "Hyperbolic", "https://api.hyperbolic.xyz/v1", "HYPERBOLIC_API_KEY", "meta-llama/Llama-3.3-70B-Instruct"],
    ["nebius", "Nebius", "https://api.studio.nebius.com/v1", "NEBIUS_API_KEY", "meta-llama/Llama-3.3-70B-Instruct"],
    ["lambda", "Lambda", "https://api.lambda.ai/v1", "LAMBDA_API_KEY", "llama3.3-70b-instruct-fp8"],
    ["crusoe", "Crusoe", "https://api.crusoecloud.com/v1", "CRUSOE_API_KEY", "meta-llama/Llama-3.3-70B-Instruct"],
    ["baseten", "Baseten", "https://inference.baseten.co/v1", "BASETEN_API_KEY", "deepseek-ai/DeepSeek-V3-0324"],
    ["featherless", "Featherless", "https://api.featherless.ai/v1", "FEATHERLESS_API_KEY", "meta-llama/Llama-3.3-70B-Instruct"],
    ["kluster", "Kluster", "https://api.kluster.ai/v1", "KLUSTER_API_KEY", "deepseek-ai/DeepSeek-V3"],
    ["inference-net", "Inference.net", "https://api.inference.net/v1", "INFERENCE_API_KEY", "meta-llama/llama-3.3-70b-instruct/fp-8"],
    ["avian", "Avian", "https://api.avian.io/v1", "AVIAN_API_KEY", "deepseek/deepseek-v3"],
    ["chutes", "Chutes", "https://llm.chutes.ai/v1", "CHUTES_API_KEY", "deepseek-ai/DeepSeek-V3-0324"],
    ["venice", "Venice", "https://api.venice.ai/api/v1", "VENICE_API_KEY", "llama-3.3-70b"],
    ["nano-gpt", "NanoGPT", "https://nano-gpt.com/api/v1", "NANO_GPT_API_KEY", "gpt-5"],
    ["requesty", "Requesty", "https://router.requesty.ai/v1", "REQUESTY_API_KEY", "openai/gpt-5"],
    ["helicone", "Helicone", "https://ai-gateway.helicone.ai/v1", "HELICONE_API_KEY", "gpt-5"],
    ["portkey", "Portkey", "https://api.portkey.ai/v1", "PORTKEY_API_KEY", "gpt-5"],
    ["litellm", "LiteLLM Proxy", "http://localhost:4000/v1", "LITELLM_API_KEY", "gpt-5"],
    ["cloudflare", "Cloudflare Workers AI", "https://api.cloudflare.com/client/v4/accounts/{account}/ai/v1", "CLOUDFLARE_API_TOKEN", "@cf/meta/llama-3.3-70b-instruct-fp8-fast"],
    ["databricks", "Databricks", "https://{workspace}.cloud.databricks.com/serving-endpoints", "DATABRICKS_TOKEN", "databricks-meta-llama-3-3-70b-instruct"],
    ["snowflake", "Snowflake Cortex", "https://{account}.snowflakecomputing.com/api/v2/cortex", "SNOWFLAKE_TOKEN", "llama3.3-70b"],
    ["sap", "SAP AI Core", "https://api.ai.{region}.aws.ml.hana.ondemand.com/v2", "SAP_AI_TOKEN", "gpt-5"],
    ["oracle", "Oracle OCI GenAI", "https://inference.generativeai.{region}.oci.oraclecloud.com/20231130", "OCI_TOKEN", "meta.llama-3.3-70b-instruct"],
    ["ibm", "IBM watsonx", "https://{region}.ml.cloud.ibm.com/ml/v1", "IBM_API_KEY", "meta-llama/llama-3-3-70b-instruct"],
    ["upstage", "Upstage Solar", "https://api.upstage.ai/v1", "UPSTAGE_API_KEY", "solar-pro2"],
    ["naver", "Naver HyperCLOVA", "https://clovastudio.stream.ntruss.com/v1", "CLOVA_API_KEY", "HCX-005"],
    ["kakao", "Kakao", "https://api.kakaobrain.com/v1", "KAKAO_API_KEY", "ko-gpt"],
    ["lg", "LG EXAONE", "https://api.exaone.ai/v1", "EXAONE_API_KEY", "exaone-4.0"],
    ["skt", "SKT A.X", "https://api.ax.skt.ai/v1", "SKT_API_KEY", "ax-4.0"],
    ["tencent", "Tencent Hunyuan", "https://api.hunyuan.cloud.tencent.com/v1", "HUNYUAN_API_KEY", "hunyuan-turbos-latest"],
    ["bytedance", "ByteDance Doubao", "https://ark.cn-beijing.volces.com/api/v3", "DOUBAO_API_KEY", "doubao-seed-1-6"],
    ["sensetime", "SenseTime", "https://api.sensenova.cn/v1", "SENSENOVA_API_KEY", "SenseChat-5"],
    ["01ai", "01.AI Yi", "https://api.lingyiwanwu.com/v1", "YI_API_KEY", "yi-lightning"],
    ["baichuan", "Baichuan", "https://api.baichuan-ai.com/v1", "BAICHUAN_API_KEY", "Baichuan4"],
    ["internlm", "InternLM", "https://chat.intern-ai.org.cn/api/v1", "INTERNLM_API_KEY", "internlm3-latest"],
    ["aihubmix", "AIHubMix", "https://aihubmix.com/v1", "AIHUBMIX_API_KEY", "gpt-5"],
    ["302ai", "302.AI", "https://api.302.ai/v1", "AI302_API_KEY", "gpt-5"],
    ["ppinfra", "PPIO", "https://api.ppinfra.com/v3/openai", "PPIO_API_KEY", "deepseek/deepseek-v3"],
    ["gitee", "Gitee AI", "https://ai.gitee.com/v1", "GITEE_API_KEY", "DeepSeek-V3"],
    ["modelscope", "ModelScope", "https://api-inference.modelscope.cn/v1", "MODELSCOPE_API_KEY", "deepseek-ai/DeepSeek-V3"]
  ];
  EASYDEV_MODELS = [
    m("easydev-free-code", 128000),
    m("easydev-free-fast", 128000),
    m("easydev-free-vision", 128000),
    m("easydev-free-reasoning", 128000),
    m("auto", 128000),
    m("easydev-local", 32768)
  ];
  BUILTIN_PROVIDERS = [
    {
      id: "easydev",
      name: "Easy Dev (free)",
      kind: "openai",
      baseURL: "https://easy-dev.aivern.online/v1",
      env: ["EASYDEV_API_KEY", "EASYDEV_ZEN_KEY"],
      models: EASYDEV_MODELS,
      free: true,
      note: "Free models via your personal edz_ key (website settings). Daily token quota applies to regular accounts."
    },
    {
      id: "zen",
      name: "Easy Dev Zen (free, legacy alias of easydev)",
      kind: "openai",
      baseURL: "https://easy-dev.aivern.online/v1",
      env: ["EASYDEV_ZEN_KEY", "EASYDEV_API_KEY"],
      models: EASYDEV_MODELS,
      free: true,
      note: "Legacy alias of the easydev provider; prefer easydev/<model>."
    },
    {
      id: "zai",
      name: "Z.ai (GLM, free flash models)",
      kind: "openai",
      baseURL: "https://api.z.ai/api/paas/v4",
      env: ["ZAI_API_KEY"],
      models: [m("glm-4.7-flash"), m("glm-4.5-flash"), m("glm-4.6v-flash")],
      free: true,
      note: "GLM flash models are priced Free; other GLM models on the same key are billed."
    },
    {
      id: "kilo",
      name: "Kilo AI Gateway (free models)",
      kind: "openai",
      baseURL: "https://ai-gateway.kilo.ai/api/v1",
      env: ["KILO_API_KEY"],
      models: [m("kilo-auto/free")],
      free: true,
      keylessEnv: "KILO_KEYLESS_ENABLED",
      note: "Anonymous free models are per-IP limited and free routes may log prompts/outputs. Keyless use needs KILO_KEYLESS_ENABLED=true."
    },
    {
      id: "ovh",
      name: "OVHcloud AI Endpoints",
      kind: "openai",
      baseURL: "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1",
      env: ["OVH_API_KEY"],
      models: [m("gpt-oss-20b"), m("Meta-Llama-3_3-70B-Instruct")],
      free: true,
      keylessEnv: "OVH_KEYLESS_ENABLED",
      note: "Anonymous tier is 2 requests/min per IP per model; keyed chat is billed per token. Keyless use needs OVH_KEYLESS_ENABLED=true."
    },
    {
      id: "aihorde",
      name: "AI Horde (keyless community)",
      kind: "openai",
      baseURL: "https://oai.aihorde.net/v1",
      env: ["AIHORDE_API_KEY"],
      models: [m("koboldcpp/Meta-Llama-3.1-8B-Instruct")],
      free: true,
      keylessEnv: "AIHORDE_KEYLESS_ENABLED",
      note: "Prompts are served by volunteer workers: never send personal/confidential data. Keyless use needs AIHORDE_KEYLESS_ENABLED=true."
    },
    {
      id: "freellmapi",
      name: "FreeLLMAPI (local sidecar, personal use only)",
      kind: "openai",
      baseURL: "http://127.0.0.1:3001/v1",
      env: ["FREELLMAPI_API_KEY"],
      models: [m("auto")],
      free: true,
      note: "WARNING: personal experimentation only. Do not expose to public users without owner approval + upstream terms check."
    },
    {
      id: "anthropic",
      name: "Anthropic",
      kind: "anthropic",
      baseURL: "https://api.anthropic.com/v1",
      env: ["ANTHROPIC_API_KEY"],
      models: [m("claude-sonnet-4-5", 200000, 3, 15), m("claude-opus-4-1", 200000, 15, 75), m("claude-haiku-4-5", 200000, 1, 5)]
    },
    {
      id: "google",
      name: "Google Gemini",
      kind: "gemini",
      baseURL: "https://generativelanguage.googleapis.com/v1beta",
      env: ["GEMINI_API_KEY", "GOOGLE_GENERATIVE_AI_API_KEY"],
      models: [m("gemini-2.5-pro", 1048576, 1.25, 10), m("gemini-2.5-flash", 1048576, 0.3, 2.5)]
    },
    { id: "mock", name: "Mock (offline test provider)", kind: "mock", env: [], models: [m("mock-1", 128000, 0, 0)] },
    ...OPENAI_COMPAT.map(([id, name, url, env, model]) => oa(id, name, url, env, [m(model)]))
  ];
  extra = {
    openai: [m("gpt-5", 400000, 1.25, 10), m("gpt-5-mini", 400000, 0.25, 2), m("gpt-4.1", 1047576, 2, 8), m("o3", 200000, 2, 8)],
    openrouter: [m("openai/gpt-5", 400000, 1.25, 10), m("anthropic/claude-sonnet-4.5", 200000, 3, 15), m("google/gemini-2.5-pro", 1048576, 1.25, 10), m("deepseek/deepseek-chat-v3-0324", 164000, 0.27, 1.1)],
    ollama: [m("llama3.3", 128000), m("qwen3-coder", 262144), m("deepseek-r1", 128000)]
  };
  for (const p of BUILTIN_PROVIDERS)
    if (extra[p.id])
      p.models = extra[p.id];
  FREE_NOTES = {
    groq: "Free plan with per-model daily limits; no card.",
    google: "AI Studio free tier (rate/region limits); free-tier data may be used to improve Google products.",
    openrouter: ":free models are $0 but capped; the free lineup rotates.",
    cerebras: "Trial only (one-time credit after adding a card); no permanent free tier.",
    cloudflare: "Workers Free: 10,000 Neurons/day shared across models.",
    nvidia: "Free Endpoint models for prototyping under trial terms; no confidential data.",
    sambanova: "Free tier 20 requests/day + 200k tokens/day per model; Preview/evaluation-only.",
    huggingface: "No free credits for free accounts; needs bought/PRO credits.",
    ollama: "Local models on your own machine; nothing leaves it.",
    lmstudio: "Local models on your own machine; nothing leaves it.",
    llamacpp: "Local models on your own machine; nothing leaves it.",
    vllm: "Local/self-hosted endpoint."
  };
  for (const p of BUILTIN_PROVIDERS)
    if (FREE_NOTES[p.id]) {
      p.free = true;
      p.note ??= FREE_NOTES[p.id];
    }
});

// packages/core/src/tools.ts
import { existsSync as existsSync8, mkdirSync as mkdirSync4, readFileSync as readFileSync8, readdirSync as readdirSync3, statSync, writeFileSync as writeFileSync4 } from "node:fs";
import { dirname, join as join9, relative, resolve as resolve2, sep as sep2 } from "node:path";
function truncate(text, max = MAX_OUTPUT) {
  return text.length <= max ? text : text.slice(0, max) + `
… [truncated ${text.length - max} chars]`;
}
function gitignorePatterns(root) {
  const out = ["node_modules", ".git", "dist", ".easydev"];
  try {
    out.push(...readFileSync8(join9(root, ".gitignore"), "utf8").split(`
`).map((l) => l.trim()).filter((l) => l && !l.startsWith("#") && !l.startsWith("!")));
  } catch {}
  return out;
}
function isIgnored(rel, patterns) {
  return patterns.some((p) => {
    const clean = p.replace(/^\//, "").replace(/\/$/, "");
    return rel === clean || rel.startsWith(clean + "/") || rel.split("/").includes(clean) || clean.includes("*") && new RegExp("^" + clean.split("*").join(".*") + "$").test(rel);
  });
}
function walk(root, dir = root, depth = 0, out = []) {
  if (depth > 12 || out.length > 20000)
    return out;
  const patterns = gitignorePatterns(root);
  let entries = [];
  try {
    entries = readdirSync3(dir);
  } catch {
    return out;
  }
  for (const name of entries) {
    const full = join9(dir, name);
    const rel = relative(root, full).split(sep2).join("/");
    if (isIgnored(rel, patterns))
      continue;
    try {
      if (statSync(full).isDirectory())
        walk(root, full, depth + 1, out);
      else
        out.push(rel);
    } catch {}
  }
  return out;
}
function globToRegExp(glob) {
  let re = "";
  for (let i = 0;i < glob.length; i++) {
    if (glob.startsWith("**/", i)) {
      re += "(?:.*/)?";
      i += 2;
    } else if (glob.startsWith("**", i)) {
      re += ".*";
      i += 1;
    } else if (glob[i] === "*")
      re += "[^/]*";
    else if (glob[i] === "?")
      re += "[^/]";
    else
      re += glob[i].replace(/[.+^${}()|[\]\\]/g, "\\$&");
  }
  return new RegExp("^" + re + "$");
}
async function guard(ctx, tool, target, pathArg, detail) {
  if (ctx.signal?.aborted)
    throw new Error("Interrupted");
  const res = await ctx.gate.check(tool, target, pathArg, detail);
  if (!res.ok)
    throw new Error(res.reason);
}
function shellArgv(command, platform = process.platform) {
  return platform === "win32" ? ["cmd", "/c", command] : ["bash", "-lc", command];
}
function diffPreview(path, before, after) {
  const oldLines = before === null ? [] : before.split(`
`);
  const newLines = after.split(`
`);
  const out = [`--- ${before === null ? "/dev/null" : "a/" + path}`, `+++ b/${path}`];
  let start = 0;
  while (start < oldLines.length && start < newLines.length && oldLines[start] === newLines[start])
    start++;
  let endOld = oldLines.length, endNew = newLines.length;
  while (endOld > start && endNew > start && oldLines[endOld - 1] === newLines[endNew - 1]) {
    endOld--;
    endNew--;
  }
  const ctxFrom = Math.max(0, start - 2);
  for (let i = ctxFrom;i < start; i++)
    out.push(" " + oldLines[i]);
  for (let i = start;i < endOld; i++)
    out.push("-" + oldLines[i]);
  for (let i = start;i < endNew; i++)
    out.push("+" + newLines[i]);
  for (let i = endOld;i < Math.min(oldLines.length, endOld + 2); i++)
    out.push(" " + oldLines[i]);
  if (out.length > MAX_DIFF_LINES + 2)
    return [...out.slice(0, MAX_DIFF_LINES + 2), `… diff truncated (${out.length - MAX_DIFF_LINES - 2} more lines)`].join(`
`);
  return out.join(`
`);
}
function builtinTools() {
  return [
    {
      name: "bash",
      description: "Run a shell command in the project root. Supports timeout (ms).",
      schema: object({ command: s, timeout: number2().optional(), workdir: s.optional() }),
      async execute(args, ctx) {
        const command = String(args.command);
        await guard(ctx, "bash", command);
        const proc = Bun.spawn(shellArgv(command), { cwd: args.workdir ? resolve2(ctx.root, String(args.workdir)) : ctx.root, stdout: "pipe", stderr: "pipe", signal: ctx.signal });
        const timeout = Number(args.timeout ?? 120000);
        const timer = setTimeout(() => proc.kill(), timeout);
        const [out, err, code] = await Promise.all([new Response(proc.stdout).text(), new Response(proc.stderr).text(), proc.exited]);
        clearTimeout(timer);
        return truncate(`exit ${code}
${out}${err ? `
[stderr]
` + err : ""}`);
      }
    },
    {
      name: "read",
      description: "Read a file (optional offset/limit lines). Binary and >1MB files are rejected safely.",
      schema: object({ filePath: s, offset: number2().optional(), limit: number2().optional() }),
      async execute(args, ctx) {
        const path = String(args.filePath);
        await guard(ctx, "read", path, path);
        const full = resolve2(ctx.root, path);
        if (!existsSync8(full))
          throw new Error(`File not found: ${path}. Use glob/list to find files.`);
        const st = statSync(full);
        if (st.isDirectory())
          return readdirSync3(full).join(`
`);
        if (st.size > 1024 * 1024)
          throw new Error(`File too large (${st.size} bytes): ${path}. Read a range with offset/limit via bash sed, or grep it.`);
        const buf = readFileSync8(full);
        if (buf.includes(0))
          throw new Error(`Binary file: ${path}`);
        const lines = buf.toString("utf8").split(`
`);
        const offset = Number(args.offset ?? 1) - 1, limit = Number(args.limit ?? 2000);
        return truncate(lines.slice(offset, offset + limit).map((l, i) => `${offset + i + 1}: ${l}`).join(`
`));
      }
    },
    {
      name: "write",
      description: "Write a whole file (creates parent dirs).",
      schema: object({ filePath: s, content: s }),
      async execute(args, ctx) {
        const path = String(args.filePath);
        const full = resolve2(ctx.root, path);
        const before = existsSync8(full) && statSync(full).isFile() ? readFileSync8(full, "utf8") : null;
        await guard(ctx, "edit", path, path, diffPreview(path, before, String(args.content)));
        mkdirSync4(dirname(full), { recursive: true });
        writeFileSync4(full, String(args.content));
        ctx.onEvent?.("file.edited", { path });
        return `Wrote ${path} (${String(args.content).length} chars)`;
      }
    },
    {
      name: "edit",
      description: "Exact string replacement in a file. oldString must be unique unless replaceAll.",
      schema: object({ filePath: s, oldString: s, newString: s, replaceAll: boolean2().optional() }),
      async execute(args, ctx) {
        const path = String(args.filePath);
        const full = resolve2(ctx.root, path);
        const text = readFileSync8(full, "utf8");
        const oldS = String(args.oldString), newS = String(args.newString);
        const count = text.split(oldS).length - 1;
        if (count === 0)
          throw new Error(`oldString not found in ${path}. Read the file first and copy exact text.`);
        if (count > 1 && !args.replaceAll)
          throw new Error(`oldString occurs ${count} times in ${path}; add context or set replaceAll.`);
        const next = args.replaceAll ? text.split(oldS).join(newS) : text.replace(oldS, newS);
        await guard(ctx, "edit", path, path, diffPreview(path, text, next));
        writeFileSync4(full, next);
        ctx.onEvent?.("file.edited", { path });
        return `Edited ${path}
--- diff ---
-${oldS.slice(0, 500)}
+${newS.slice(0, 500)}`;
      }
    },
    {
      name: "multiedit",
      description: "Apply several exact edits across files atomically-ish.",
      schema: object({ edits: array(object({ filePath: s, oldString: s, newString: s })) }),
      async execute(args, ctx) {
        const edits = args.edits;
        const results = [];
        for (const e of edits)
          results.push(await builtinTools().find((t) => t.name === "edit").execute(e, ctx));
        return results.join(`
`);
      }
    },
    {
      name: "patch",
      description: "Apply a unified diff patch via git apply.",
      schema: object({ patchText: s }),
      async execute(args, ctx) {
        await guard(ctx, "edit", "patch", undefined, String(args.patchText).slice(0, 4000));
        const proc = Bun.spawn(["git", "apply", "--whitespace=nowarn", "-"], { cwd: ctx.root, stdin: "pipe", stdout: "pipe", stderr: "pipe", signal: ctx.signal });
        proc.stdin.write(String(args.patchText));
        await proc.stdin.end();
        const err = await new Response(proc.stderr).text();
        const code = await proc.exited;
        if (code !== 0)
          throw new Error(`git apply failed: ${err}`);
        return "Patch applied";
      }
    },
    {
      name: "glob",
      description: "Find files by glob pattern, respecting .gitignore.",
      schema: object({ pattern: s, path: s.optional() }),
      async execute(args, ctx) {
        const re = globToRegExp(String(args.pattern));
        const files = walk(ctx.root).filter((f) => re.test(f));
        return truncate(files.slice(0, 500).join(`
`) || "No matches");
      }
    },
    {
      name: "grep",
      description: "Search file contents by regex (ripgrep if available).",
      schema: object({ pattern: s, path: s.optional(), include: s.optional() }),
      async execute(args, ctx) {
        const pattern = String(args.pattern);
        const rg = Bun.which("rg");
        if (rg) {
          const proc = Bun.spawn([rg, "-n", "--max-count", "5", pattern, args.path ? String(args.path) : "."], { cwd: ctx.root, stdout: "pipe", stderr: "pipe", signal: ctx.signal });
          const out = await new Response(proc.stdout).text();
          await proc.exited;
          return truncate(out || "No matches");
        }
        const re = new RegExp(pattern);
        const hits = [];
        for (const f of walk(ctx.root)) {
          if (hits.length > 200)
            break;
          try {
            readFileSync8(join9(ctx.root, f), "utf8").split(`
`).forEach((l, i) => {
              if (re.test(l))
                hits.push(`${f}:${i + 1}: ${l.trim()}`);
            });
          } catch {}
        }
        return truncate(hits.join(`
`) || "No matches");
      }
    },
    {
      name: "list",
      description: "List a directory tree (gitignore-aware).",
      schema: object({ path: s.optional() }),
      async execute(args, ctx) {
        const dir = resolve2(ctx.root, String(args.path ?? "."));
        return truncate(walk(ctx.root, dir).slice(0, 500).join(`
`) || "(empty)");
      }
    },
    {
      name: "webfetch",
      description: "Fetch a URL as text/markdown.",
      schema: object({ url: s, format: _enum(["text", "markdown", "html"]).optional() }),
      async execute(args, ctx) {
        const url = String(args.url);
        await guard(ctx, "webfetch", url);
        const res = await fetch(url, { headers: { "user-agent": "easydev/0.1" }, signal: ctx.signal });
        if (!res.ok)
          throw new Error(`HTTP ${res.status} fetching ${url}`);
        let text = await res.text();
        if (args.format !== "html")
          text = text.replace(/<script[\s\S]*?<\/script>/gi, "").replace(/<style[\s\S]*?<\/style>/gi, "").replace(/<[^>]+>/g, " ").replace(/\s+/g, " ");
        return truncate(text);
      }
    },
    {
      name: "websearch",
      description: "Search the web (DuckDuckGo HTML endpoint, no key needed).",
      schema: object({ query: s }),
      async execute(args, ctx) {
        await guard(ctx, "websearch", String(args.query));
        const res = await fetch(`https://html.duckduckgo.com/html/?q=${encodeURIComponent(String(args.query))}`, { headers: { "user-agent": "Mozilla/5.0" }, signal: ctx.signal });
        const html = await res.text();
        const results = [...html.matchAll(/class="result__a" href="([^"]+)"[^>]*>([^<]+)</g)].slice(0, 8).map((mm) => `- ${mm[2]}
  ${decodeURIComponent(mm[1].split("uddg=")[1] ?? mm[1])}`);
        return results.join(`
`) || "No results";
      }
    },
    {
      name: "todowrite",
      description: "Replace the session todo list.",
      schema: object({ todos: array(object({ content: s, status: _enum(["pending", "in_progress", "completed", "cancelled"]), priority: _enum(["high", "medium", "low"]).optional() })) }),
      async execute(args, ctx) {
        ctx.todos.length = 0;
        for (const t of args.todos)
          ctx.todos.push({ content: t.content, status: t.status, priority: t.priority ?? "medium" });
        ctx.onEvent?.("todo.updated", ctx.todos);
        return ctx.todos.map((t) => `[${t.status}] ${t.content}`).join(`
`);
      }
    },
    {
      name: "todoread",
      description: "Read the session todo list.",
      schema: object({}),
      async execute(_a, ctx) {
        return ctx.todos.map((t) => `[${t.status}] ${t.content}`).join(`
`) || "(no todos)";
      }
    },
    {
      name: "task",
      description: "Delegate to a subagent (general/explore/custom) in a child session.",
      schema: object({ description: s, prompt: s, subagent_type: s.optional() }),
      async execute(args, ctx) {
        if (!ctx.runTask)
          throw new Error("Subagents unavailable in this context");
        return truncate(await ctx.runTask(String(args.subagent_type ?? "general"), String(args.prompt)));
      }
    },
    {
      name: "lsp",
      description: "Language server: diagnostics|definition|references|hover|symbols.",
      schema: object({ operation: s, filePath: s.optional(), line: number2().optional(), character: number2().optional(), query: s.optional() }),
      async execute(args, ctx) {
        if (!ctx.lsp)
          throw new Error("No LSP server available for this project (install typescript-language-server / pyright / gopls / rust-analyzer)");
        return truncate(await ctx.lsp(String(args.operation), args));
      }
    },
    {
      name: "skill",
      description: "Load a SKILL.md skill by name.",
      schema: object({ name: s }),
      async execute(args, ctx) {
        if (!ctx.loadSkill)
          throw new Error("Skills unavailable");
        return truncate(await ctx.loadSkill(String(args.name)));
      }
    },
    {
      name: "question",
      description: "Ask the user a multiple-choice question.",
      schema: object({ question: s, options: array(s) }),
      async execute(args, ctx) {
        if (!ctx.askQuestion)
          return `Question (no interactive user): ${args.question} Options: ${args.options.join(", ")}`;
        return ctx.askQuestion(String(args.question), args.options);
      }
    }
  ];
}
function toolJsonSchema(t) {
  const shape = t.schema.shape ?? {};
  const properties = {};
  const required = [];
  for (const [k, v] of Object.entries(shape)) {
    const def = v.def;
    const type = def?.type === "optional" ? def?.innerType?.def?.type : def?.type;
    properties[k] = { type: type === "array" ? "array" : type === "number" ? "number" : type === "boolean" ? "boolean" : type === "object" ? "object" : "string" };
    if (def?.type !== "optional")
      required.push(k);
  }
  return { type: "object", properties, required };
}
var MAX_OUTPUT = 30000, MAX_DIFF_LINES = 60, s;
var init_tools = __esm(() => {
  init_zod();
  s = string2();
});

// packages/core/src/llm.ts
class LLM {
  config;
  provider;
  modelID;
  apiKey;
  baseURL;
  constructor(ref, config) {
    this.config = config;
    const providers = loadProviders().filter((p) => !(config.disabled_providers ?? []).includes(p.id));
    const found = findModel(providers, ref);
    if (!found)
      throw new Error(`Unknown provider/model "${ref}". Run \`easydev models\` or \`easydev auth login\`.`);
    this.provider = found.provider;
    this.modelID = found.model.id;
    const over = config.provider?.[this.provider.id];
    this.baseURL = over?.baseURL ?? this.provider.baseURL;
    this.apiKey = resolveKey(this.provider, over?.apiKey);
    if (!this.apiKey && this.provider.kind !== "mock")
      throw new Error(`No credentials for ${this.provider.id}. Run \`easydev auth login ${this.provider.id}\` or set ${this.provider.env[0]}.`);
  }
  async chat(messages, tools, onToken, opts = {}) {
    switch (this.provider.kind) {
      case "mock":
        return this.mock(messages, onToken, opts);
      case "anthropic":
        return this.anthropic(messages, tools, onToken, opts);
      case "gemini":
        return this.gemini(messages, tools, onToken, opts);
      default:
        return this.openai(messages, tools, onToken, opts);
    }
  }
  async mock(messages, onToken, opts = {}) {
    if (opts.signal?.aborted)
      throw new Error("Interrupted");
    const lastTool = [...messages].reverse().find((m) => m.role === "tool");
    const lastUser = [...messages].reverse().find((m) => m.role === "user")?.content ?? "";
    const done = messages.some((m) => m.role === "assistant" && m.toolCalls?.length) && lastTool;
    let result;
    const write = lastUser.match(/create file (\S+) with (?:content )?(.+)/is) ?? lastUser.match(/write (.+?) to (\S+)/is);
    const run = lastUser.match(/run (?:command )?`([^`]+)`/i) ?? lastUser.match(/^run (.+)$/im);
    if (done)
      result = { content: `Done. Tool result: ${lastTool.content.slice(0, 300)}`, toolCalls: [], inputTokens: 10, outputTokens: 10, model: this.modelID, provider: "mock" };
    else if (write && lastUser.toLowerCase().includes("create file"))
      result = { content: "", toolCalls: [{ id: "call_1", name: "write", args: { filePath: write[1], content: write[2].trim() } }], inputTokens: 10, outputTokens: 10, model: this.modelID, provider: "mock" };
    else if (write)
      result = { content: "", toolCalls: [{ id: "call_1", name: "write", args: { filePath: write[2], content: write[1].trim() } }], inputTokens: 10, outputTokens: 10, model: this.modelID, provider: "mock" };
    else if (run)
      result = { content: "", toolCalls: [{ id: "call_1", name: "bash", args: { command: run[1].trim() } }], inputTokens: 10, outputTokens: 10, model: this.modelID, provider: "mock" };
    else
      result = { content: `[mock] ${lastUser}`, toolCalls: [], inputTokens: 10, outputTokens: 10, model: this.modelID, provider: "mock" };
    if (result.content && onToken)
      for (const chunk of result.content.match(/.{1,16}/gs) ?? [])
        onToken(chunk);
    return result;
  }
  async openai(messages, tools, onToken, opts = {}) {
    const body = {
      model: this.modelID,
      stream: Boolean(onToken),
      temperature: opts.temperature,
      top_p: opts.top_p,
      max_tokens: opts.maxTokens,
      reasoning_effort: opts.reasoningEffort,
      messages: messages.map((m) => m.role === "tool" ? { role: "tool", tool_call_id: m.toolCallID, content: m.content } : {
        role: m.role,
        content: m.images?.length ? [{ type: "text", text: m.content }, ...m.images.map((u) => ({ type: "image_url", image_url: { url: u } }))] : m.content,
        ...m.toolCalls?.length ? { tool_calls: m.toolCalls.map((t) => ({ id: t.id, type: "function", function: { name: t.name, arguments: JSON.stringify(t.args) } })) } : {}
      }),
      tools: tools.length ? tools.map((t) => ({ type: "function", function: { name: t.name, description: t.description, parameters: toolJsonSchema(t) } })) : undefined
    };
    const authHeader = this.apiKey && !["keyless", "local"].includes(this.apiKey) ? { authorization: `Bearer ${this.apiKey}` } : {};
    const res = await fetch(`${this.baseURL}/chat/completions`, {
      method: "POST",
      signal: opts.signal,
      headers: { "content-type": "application/json", ...authHeader, ...this.config.provider?.[this.provider.id]?.headers ?? {} },
      body: JSON.stringify(body)
    });
    if (!res.ok)
      throw new Error(`${this.provider.id} HTTP ${res.status}: ${(await res.text()).slice(0, 400)}`);
    if (!onToken || !res.body) {
      const data = await res.json();
      const msg = data.choices[0].message;
      return {
        content: msg.content ?? "",
        inputTokens: data.usage?.prompt_tokens ?? 0,
        outputTokens: data.usage?.completion_tokens ?? 0,
        model: this.modelID,
        provider: this.provider.id,
        toolCalls: (msg.tool_calls ?? []).map((t) => ({ id: t.id, name: t.function.name, args: safeParse2(t.function.arguments) }))
      };
    }
    let content = "", inputTokens = 0, outputTokens = 0;
    const calls = new Map;
    const reader = res.body.getReader();
    const decoder = new TextDecoder;
    let buffer = "";
    for (;; ) {
      const { done, value } = await reader.read();
      if (done)
        break;
      buffer += decoder.decode(value, { stream: true });
      const lines = buffer.split(`
`);
      buffer = lines.pop() ?? "";
      for (const line of lines) {
        if (!line.startsWith("data: ") || line.includes("[DONE]"))
          continue;
        try {
          const chunk = JSON.parse(line.slice(6));
          const delta = chunk.choices?.[0]?.delta;
          if (delta?.content) {
            content += delta.content;
            onToken(delta.content);
          }
          for (const tc of delta?.tool_calls ?? []) {
            const cur = calls.get(tc.index) ?? { id: tc.id ?? `call_${tc.index}`, name: "", args: "" };
            if (tc.function?.name)
              cur.name += tc.function.name;
            if (tc.function?.arguments)
              cur.args += tc.function.arguments;
            calls.set(tc.index, cur);
          }
          if (chunk.usage) {
            inputTokens = chunk.usage.prompt_tokens;
            outputTokens = chunk.usage.completion_tokens;
          }
        } catch {}
      }
    }
    return {
      content,
      inputTokens,
      outputTokens,
      model: this.modelID,
      provider: this.provider.id,
      toolCalls: [...calls.values()].map((c) => ({ id: c.id, name: c.name, args: safeParse2(c.args) }))
    };
  }
  async anthropic(messages, tools, onToken, opts = {}) {
    const system = messages.filter((m) => m.role === "system").map((m) => m.content).join(`
`);
    const body = {
      model: this.modelID,
      max_tokens: opts.maxTokens ?? 8192,
      temperature: opts.temperature,
      system,
      messages: messages.filter((m) => m.role !== "system").map((m) => m.role === "tool" ? { role: "user", content: [{ type: "tool_result", tool_use_id: m.toolCallID, content: m.content }] } : { role: m.role, content: m.toolCalls?.length ? [...m.content ? [{ type: "text", text: m.content }] : [], ...m.toolCalls.map((t) => ({ type: "tool_use", id: t.id, name: t.name, input: t.args }))] : m.content }),
      tools: tools.map((t) => ({ name: t.name, description: t.description, input_schema: toolJsonSchema(t) }))
    };
    const res = await fetch(`${this.baseURL}/messages`, {
      method: "POST",
      signal: opts.signal,
      headers: { "content-type": "application/json", "x-api-key": this.apiKey, "anthropic-version": "2023-06-01" },
      body: JSON.stringify(body)
    });
    if (!res.ok)
      throw new Error(`anthropic HTTP ${res.status}: ${(await res.text()).slice(0, 400)}`);
    const data = await res.json();
    const content = data.content.filter((c) => c.type === "text").map((c) => c.text).join("");
    if (content && onToken)
      onToken(content);
    return {
      content,
      inputTokens: data.usage.input_tokens,
      outputTokens: data.usage.output_tokens,
      model: this.modelID,
      provider: "anthropic",
      toolCalls: data.content.filter((c) => c.type === "tool_use").map((c) => ({ id: c.id, name: c.name, args: c.input ?? {} }))
    };
  }
  async gemini(messages, tools, onToken, opts = {}) {
    const system = messages.filter((m) => m.role === "system").map((m) => m.content).join(`
`);
    const body = {
      systemInstruction: { parts: [{ text: system }] },
      contents: messages.filter((m) => m.role !== "system").map((m) => m.role === "tool" ? { role: "user", parts: [{ functionResponse: { name: m.name ?? "tool", response: { result: m.content } } }] } : {
        role: m.role === "assistant" ? "model" : "user",
        parts: m.toolCalls?.length ? m.toolCalls.map((t) => ({ functionCall: { name: t.name, args: t.args } })) : [{ text: m.content }]
      }),
      tools: tools.length ? [{ functionDeclarations: tools.map((t) => ({ name: t.name, description: t.description, parameters: toolJsonSchema(t) })) }] : undefined,
      generationConfig: { temperature: opts.temperature, topP: opts.top_p, maxOutputTokens: opts.maxTokens }
    };
    const res = await fetch(`${this.baseURL}/models/${this.modelID}:generateContent?key=${this.apiKey}`, {
      method: "POST",
      signal: opts.signal,
      headers: { "content-type": "application/json" },
      body: JSON.stringify(body)
    });
    if (!res.ok)
      throw new Error(`gemini HTTP ${res.status}: ${(await res.text()).slice(0, 400)}`);
    const data = await res.json();
    const parts = data.candidates[0]?.content.parts ?? [];
    const content = parts.filter((p) => p.text).map((p) => p.text).join("");
    if (content && onToken)
      onToken(content);
    return {
      content,
      inputTokens: data.usageMetadata?.promptTokenCount ?? 0,
      outputTokens: data.usageMetadata?.candidatesTokenCount ?? 0,
      model: this.modelID,
      provider: "google",
      toolCalls: parts.filter((p) => p.functionCall).map((p, i) => ({ id: `call_${i}`, name: p.functionCall.name, args: p.functionCall.args }))
    };
  }
}
function safeParse2(text) {
  try {
    return JSON.parse(text);
  } catch {
    return {};
  }
}
var init_llm = __esm(() => {
  init_auth();
  init_providers();
  init_tools();
});

// packages/core/src/lsp.ts
import { extname, join as join10 } from "node:path";
async function formatFile(root, path, config) {
  if (config.formatter === false)
    return;
  const ext = extname(path);
  const table = typeof config.formatter === "object" ? config.formatter : FORMATTERS;
  for (const fmt of Object.values(table)) {
    if (!fmt.extensions.includes(ext))
      continue;
    if (!Bun.which(fmt.command[0]))
      continue;
    const proc = Bun.spawn([...fmt.command, join10(root, path)], { cwd: root, stdout: "ignore", stderr: "ignore" });
    await proc.exited;
    return;
  }
}

class LspManager {
  root;
  config;
  clients = new Map;
  constructor(root, config) {
    this.root = root;
    this.config = config;
  }
  status() {
    return Object.entries(LSP_SERVERS).map(([name, s]) => ({ name, running: this.clients.has(name), available: Boolean(Bun.which(s.command[0])) }));
  }
  async request(op, args) {
    if (this.config.lsp === false)
      throw new Error("LSP disabled in config");
    const file = String(args.filePath ?? "");
    const ext = extname(file);
    const entry = Object.entries(typeof this.config.lsp === "object" ? this.config.lsp : LSP_SERVERS).find(([, s]) => s.extensions.includes(ext));
    if (!entry)
      throw new Error(`No LSP server configured for ${ext || "this file"}`);
    const [name, server] = entry;
    if (!Bun.which(server.command[0]))
      throw new Error(`LSP server not installed: ${server.command[0]} (for ${name}). Install it and retry.`);
    let client = this.clients.get(name);
    if (!client) {
      client = new LspClient(this.root, server.command);
      await client.start();
      this.clients.set(name, client);
    }
    return client.request(op, args);
  }
  close() {
    for (const c of this.clients.values())
      c.close();
  }
}

class LspClient {
  root;
  command;
  proc;
  nextID = 1;
  pending = new Map;
  diagnostics = new Map;
  constructor(root, command) {
    this.root = root;
    this.command = command;
  }
  async start() {
    this.proc = Bun.spawn(this.command, { cwd: this.root, stdin: "pipe", stdout: "pipe", stderr: "ignore" });
    const reader = this.proc.stdout.getReader();
    let buffer = Buffer.alloc(0);
    (async () => {
      for (;; ) {
        const { done, value } = await reader.read();
        if (done)
          break;
        buffer = Buffer.concat([buffer, Buffer.from(value)]);
        for (;; ) {
          const headerEnd = buffer.indexOf(`\r
\r
`);
          if (headerEnd < 0)
            break;
          const header = buffer.slice(0, headerEnd).toString();
          const len = Number(header.match(/Content-Length: (\d+)/)?.[1] ?? 0);
          if (buffer.length < headerEnd + 4 + len)
            break;
          const body = buffer.slice(headerEnd + 4, headerEnd + 4 + len).toString();
          buffer = buffer.slice(headerEnd + 4 + len);
          try {
            const msg = JSON.parse(body);
            if (msg.method === "textDocument/publishDiagnostics" && msg.params)
              this.diagnostics.set(msg.params.uri, msg.params.diagnostics);
            if (msg.id !== undefined) {
              this.pending.get(msg.id)?.(msg.result);
              this.pending.delete(msg.id);
            }
          } catch {}
        }
      }
    })();
    await this.rpc("initialize", { processId: process.pid, rootUri: `file://${this.root}`, capabilities: {} });
    this.notify("initialized", {});
  }
  send(payload) {
    const body = JSON.stringify(payload);
    this.proc.stdin.write(`Content-Length: ${Buffer.byteLength(body)}\r
\r
${body}`);
  }
  notify(method, params) {
    this.send({ jsonrpc: "2.0", method, params });
  }
  rpc(method, params) {
    const id = this.nextID++;
    return new Promise((resolve) => {
      this.pending.set(id, resolve);
      this.send({ jsonrpc: "2.0", id, method, params });
      setTimeout(() => resolve(undefined), 1e4);
    });
  }
  async request(op, args) {
    const uri = `file://${join10(this.root, String(args.filePath ?? ""))}`;
    const position = { line: Number(args.line ?? 1) - 1, character: Number(args.character ?? 1) - 1 };
    const methods = {
      definition: ["textDocument/definition", { textDocument: { uri }, position }],
      references: ["textDocument/references", { textDocument: { uri }, position, context: { includeDeclaration: true } }],
      hover: ["textDocument/hover", { textDocument: { uri }, position }],
      symbols: ["workspace/symbol", { query: String(args.query ?? "") }]
    };
    if (op === "diagnostics") {
      this.notify("textDocument/didOpen", { textDocument: { uri, languageId: "plaintext", version: 1, text: await Bun.file(join10(this.root, String(args.filePath))).text().catch(() => "") } });
      await new Promise((r) => setTimeout(r, 800));
      return JSON.stringify(this.diagnostics.get(uri) ?? [], null, 2);
    }
    const target = methods[op];
    if (!target)
      throw new Error(`Unknown LSP operation: ${op}`);
    return JSON.stringify(await this.rpc(target[0], target[1]) ?? null, null, 2);
  }
  close() {
    this.proc?.kill();
  }
}
var LSP_SERVERS, FORMATTERS;
var init_lsp = __esm(() => {
  LSP_SERVERS = {
    typescript: { command: ["typescript-language-server", "--stdio"], extensions: [".ts", ".tsx", ".js", ".jsx"] },
    python: { command: ["pyright-langserver", "--stdio"], extensions: [".py"] },
    go: { command: ["gopls"], extensions: [".go"] },
    rust: { command: ["rust-analyzer"], extensions: [".rs"] },
    cpp: { command: ["clangd"], extensions: [".c", ".cpp", ".h", ".hpp"] },
    java: { command: ["jdtls"], extensions: [".java"] },
    php: { command: ["intelephense", "--stdio"], extensions: [".php"] },
    ruby: { command: ["solargraph", "stdio"], extensions: [".rb"] }
  };
  FORMATTERS = {
    prettier: { command: ["prettier", "--write"], extensions: [".ts", ".tsx", ".js", ".jsx", ".json", ".md", ".css", ".html"] },
    biome: { command: ["biome", "format", "--write"], extensions: [".ts", ".tsx", ".js", ".jsx", ".json"] },
    gofmt: { command: ["gofmt", "-w"], extensions: [".go"] },
    rustfmt: { command: ["rustfmt"], extensions: [".rs"] },
    ruff: { command: ["ruff", "format"], extensions: [".py"] },
    black: { command: ["black"], extensions: [".py"] }
  };
});

// packages/core/src/mcp.ts
class McpClient {
  name;
  cfg;
  proc;
  nextID = 1;
  pending = new Map;
  buffer = "";
  constructor(name, cfg) {
    this.name = name;
    this.cfg = cfg;
  }
  async connect() {
    if (this.cfg.type === "remote") {
      await this.rpc("initialize", { protocolVersion: "2024-11-05", capabilities: {}, clientInfo: { name: "easydev", version: "0.1.0" } });
      return;
    }
    if (!this.cfg.command?.length)
      throw new Error(`MCP server ${this.name}: missing command`);
    this.proc = Bun.spawn(this.cfg.command, {
      stdin: "pipe",
      stdout: "pipe",
      stderr: "ignore",
      env: { ...process.env, ...this.cfg.environment ?? {} }
    });
    const reader = this.proc.stdout.getReader();
    const decoder = new TextDecoder;
    (async () => {
      for (;; ) {
        const { done, value } = await reader.read();
        if (done)
          break;
        this.buffer += decoder.decode(value, { stream: true });
        const lines = this.buffer.split(`
`);
        this.buffer = lines.pop() ?? "";
        for (const line of lines) {
          try {
            const msg = JSON.parse(line);
            this.pending.get(msg.id)?.(msg);
            this.pending.delete(msg.id);
          } catch {}
        }
      }
    })();
    await this.rpc("initialize", { protocolVersion: "2024-11-05", capabilities: {}, clientInfo: { name: "easydev", version: "0.1.0" } });
    this.notify("notifications/initialized");
  }
  notify(method) {
    if (this.proc)
      this.proc.stdin.write(JSON.stringify({ jsonrpc: "2.0", method }) + `
`);
  }
  async rpc(method, params) {
    const id = this.nextID++;
    const payload = { jsonrpc: "2.0", id, method, params };
    if (this.cfg.type === "remote") {
      const token = loadAuth2()[`mcp:${this.name}`]?.access;
      const res = await fetch(this.cfg.url, {
        method: "POST",
        headers: { "content-type": "application/json", accept: "application/json, text/event-stream", ...this.cfg.headers ?? {}, ...token ? { authorization: `Bearer ${token}` } : {} },
        body: JSON.stringify(payload)
      });
      if (res.status === 401)
        throw new Error(`MCP ${this.name} needs auth: run \`easydev mcp auth ${this.name}\``);
      const text = await res.text();
      const line = text.split(`
`).find((l) => l.startsWith("data: "))?.slice(6) ?? text;
      return JSON.parse(line);
    }
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error(`MCP ${this.name} timeout on ${method}`)), this.cfg.timeout ?? 30000);
      this.pending.set(id, (r) => {
        clearTimeout(timer);
        resolve(r);
      });
      this.proc.stdin.write(JSON.stringify(payload) + `
`);
    });
  }
  async tools() {
    const res = await this.rpc("tools/list", {});
    if (res.error)
      throw new Error(`MCP ${this.name}: ${res.error.message}`);
    return (res.result?.tools ?? []).map((t) => ({
      name: `${this.name}_${t.name}`,
      description: t.description ?? `MCP tool ${t.name} from ${this.name}`,
      schema: record(string2(), unknown()),
      execute: async (args) => {
        const call = await this.rpc("tools/call", { name: t.name, arguments: args });
        if (call.error)
          throw new Error(call.error.message);
        return (call.result?.content ?? []).map((c) => c.text ?? "").join(`
`);
      }
    }));
  }
  close() {
    this.proc?.kill();
  }
}
async function loadMcpTools(config, onStatus) {
  const tools = [];
  const clients = [];
  for (const [name, cfg] of Object.entries(config.mcp ?? {})) {
    if (cfg.enabled === false)
      continue;
    const client = new McpClient(name, cfg);
    try {
      await client.connect();
      tools.push(...await client.tools());
      clients.push(client);
      onStatus?.(name, true);
    } catch (e) {
      onStatus?.(name, false, e.message);
    }
  }
  return { tools, clients };
}
var init_mcp = __esm(() => {
  init_zod();
  init_auth();
});

// packages/core/src/session.ts
import { createRequire } from "node:module";
import { mkdirSync as mkdirSync5 } from "node:fs";
import { join as join11 } from "node:path";

class Store {
  db;
  constructor(path = join11(dataDir(), "easydev.db")) {
    mkdirSync5(join11(path, ".."), { recursive: true });
    this.db = new Database(path);
    this.db.exec(`CREATE TABLE IF NOT EXISTS sessions(id TEXT PRIMARY KEY,title TEXT,directory TEXT,agent TEXT,model TEXT,parent_id TEXT,share_id TEXT,created INTEGER,updated INTEGER,cost REAL DEFAULT 0,input_tokens INTEGER DEFAULT 0,output_tokens INTEGER DEFAULT 0);
      CREATE TABLE IF NOT EXISTS messages(id TEXT PRIMARY KEY,session_id TEXT,role TEXT,content TEXT,tool_calls TEXT,created INTEGER);
      CREATE TABLE IF NOT EXISTS todos(session_id TEXT,content TEXT,status TEXT,priority TEXT);
      CREATE TABLE IF NOT EXISTS shares(id TEXT PRIMARY KEY,session_id TEXT,created INTEGER);`);
  }
  createSession(directory, agent = "build", model, parentID) {
    const s = { id: uid("ses_"), title: "New session", directory, agent, model, parentID, created: Date.now(), updated: Date.now(), cost: 0, inputTokens: 0, outputTokens: 0 };
    this.db.query("INSERT INTO sessions VALUES (?,?,?,?,?,?,NULL,?,?,0,0,0)").run(s.id, s.title, directory, agent, model ?? null, parentID ?? null, s.created, s.updated);
    return s;
  }
  getSession(id) {
    const r = this.db.query("SELECT * FROM sessions WHERE id=?").get(id);
    return r ? this.map(r) : undefined;
  }
  listSessions(directory) {
    const rows = directory ? this.db.query("SELECT * FROM sessions WHERE directory=? ORDER BY updated DESC").all(directory) : this.db.query("SELECT * FROM sessions ORDER BY updated DESC LIMIT 100").all();
    return rows.map((r) => this.map(r));
  }
  map(r) {
    return {
      id: r.id,
      title: r.title,
      directory: r.directory,
      agent: r.agent,
      model: r.model ?? undefined,
      parentID: r.parent_id ?? undefined,
      shareID: r.share_id ?? undefined,
      created: r.created,
      updated: r.updated,
      cost: r.cost,
      inputTokens: r.input_tokens,
      outputTokens: r.output_tokens
    };
  }
  updateSession(id, patch) {
    const cols = { title: "title", agent: "agent", model: "model", shareID: "share_id", cost: "cost", inputTokens: "input_tokens", outputTokens: "output_tokens" };
    for (const [k, v] of Object.entries(patch))
      if (cols[k])
        this.db.query(`UPDATE sessions SET ${cols[k]}=?, updated=? WHERE id=?`).run(v, Date.now(), id);
  }
  deleteSession(id) {
    this.db.query("DELETE FROM messages WHERE session_id=?").run(id);
    this.db.query("DELETE FROM todos WHERE session_id=?").run(id);
    this.db.query("DELETE FROM shares WHERE session_id=?").run(id);
    this.db.query("DELETE FROM sessions WHERE id=?").run(id);
  }
  getTodos(sessionID) {
    return this.db.query("SELECT content,status,priority FROM todos WHERE session_id=? ORDER BY rowid").all(sessionID).map((r) => ({ content: r.content, status: r.status, priority: r.priority ?? "medium" }));
  }
  setTodos(sessionID, todos) {
    this.db.query("DELETE FROM todos WHERE session_id=?").run(sessionID);
    for (const t of todos)
      this.db.query("INSERT INTO todos VALUES (?,?,?,?)").run(sessionID, t.content, t.status, t.priority ?? "medium");
  }
  addMessage(sessionID, role, content, toolCalls) {
    const msg = { id: uid("msg_"), sessionID, role, content, toolCalls, created: Date.now() };
    this.db.query("INSERT INTO messages VALUES (?,?,?,?,?,?)").run(msg.id, sessionID, role, content, toolCalls ? JSON.stringify(toolCalls) : null, msg.created);
    this.db.query("UPDATE sessions SET updated=? WHERE id=?").run(Date.now(), sessionID);
    return msg;
  }
  messages(sessionID) {
    return this.db.query("SELECT * FROM messages WHERE session_id=? ORDER BY rowid").all(sessionID).map((r) => ({
      id: r.id,
      sessionID,
      role: r.role,
      content: r.content,
      toolCalls: r.tool_calls ? JSON.parse(r.tool_calls) : undefined,
      created: r.created
    }));
  }
  deleteMessagesAfter(sessionID, messageID) {
    const m = this.db.query("SELECT rowid FROM messages WHERE id=?").get(messageID);
    if (m)
      this.db.query("DELETE FROM messages WHERE session_id=? AND rowid>?").run(sessionID, m.rowid);
  }
  fork(sessionID, messageID) {
    const src = this.getSession(sessionID);
    if (!src)
      return;
    const copy = this.createSession(src.directory, src.agent, src.model, src.id);
    this.updateSession(copy.id, { title: src.title + " (fork)" });
    for (const m of this.messages(sessionID)) {
      this.addMessage(copy.id, m.role, m.content, m.toolCalls);
      if (m.id === messageID)
        break;
    }
    this.setTodos(copy.id, this.getTodos(sessionID));
    return copy;
  }
  share(sessionID) {
    const id = uid("shr_");
    this.db.query("INSERT INTO shares VALUES (?,?,?)").run(id, sessionID, Date.now());
    this.updateSession(sessionID, { shareID: id });
    return id;
  }
  unshare(sessionID) {
    this.db.query("DELETE FROM shares WHERE session_id=?").run(sessionID);
    this.updateSession(sessionID, { shareID: undefined });
  }
  sharedSession(shareID) {
    const r = this.db.query("SELECT session_id FROM shares WHERE id=?").get(shareID);
    return r ? this.getSession(r.session_id) : undefined;
  }
  stats() {
    const r = this.db.query("SELECT COUNT(*) s, COALESCE(SUM(cost),0) c, COALESCE(SUM(input_tokens),0) i, COALESCE(SUM(output_tokens),0) o FROM sessions").get();
    const m = this.db.query("SELECT COUNT(*) c FROM messages").get();
    return { sessions: r.s, messages: m.c, cost: r.c, inputTokens: r.i, outputTokens: r.o };
  }
  exportSession(id, format = "json") {
    const s = this.getSession(id);
    if (!s)
      throw new Error(`Session not found: ${id}`);
    const msgs = this.messages(id);
    if (format === "markdown") {
      const todos = this.getTodos(id);
      return `# ${s.title}

` + msgs.map((m) => `## ${m.role}

${m.content}`).join(`

`) + (todos.length ? `

## todos

${todos.map((t) => `- [${t.status}] ${t.content}`).join(`
`)}` : "");
    }
    return JSON.stringify({ session: s, messages: msgs, todos: this.getTodos(id) }, null, 2);
  }
  importSession(json, directory) {
    const data = JSON.parse(json);
    const s = this.createSession(directory, data.session.agent, data.session.model);
    this.updateSession(s.id, { title: data.session.title });
    for (const m of data.messages)
      this.addMessage(s.id, m.role, m.content, m.toolCalls);
    if (data.todos?.length)
      this.setTodos(s.id, data.todos);
    return s;
  }
}
var Database, uid = (p = "") => p + Math.random().toString(36).slice(2, 10) + Date.now().toString(36);
var init_session = __esm(() => {
  init_config();
  Database = (() => {
    const req = createRequire(import.meta.url);
    try {
      return req("bun:sqlite").Database;
    } catch {}
    const { DatabaseSync } = req("node:sqlite");
    return class extends DatabaseSync {
      query(sql) {
        return this.prepare(sql);
      }
    };
  })();
});

// packages/core/src/snapshot.ts
import { existsSync as existsSync9, mkdirSync as mkdirSync6 } from "node:fs";
import { join as join12 } from "node:path";
async function git(root, args, env = {}) {
  const proc = Bun.spawn(["git", ...args], { cwd: root, stdout: "pipe", stderr: "pipe", env: { ...process.env, ...env } });
  const out = await new Response(proc.stdout).text();
  await new Response(proc.stderr).text();
  return { code: await proc.exited, out: out.trim() };
}
async function isGitRepo(root) {
  return (await git(root, ["rev-parse", "--is-inside-work-tree"])).code === 0;
}

class Snapshots {
  root;
  stack = [];
  redoStack = [];
  constructor(root) {
    this.root = root;
  }
  indexEnv() {
    const dir = join12(dataDir(), "snapshots");
    mkdirSync6(dir, { recursive: true });
    return { GIT_INDEX_FILE: join12(dir, Buffer.from(this.root).toString("hex").slice(0, 32) + ".index") };
  }
  async track() {
    if (!await isGitRepo(this.root))
      return;
    const env = this.indexEnv();
    await git(this.root, ["add", "-A"], env);
    const tree = await git(this.root, ["write-tree"], env);
    if (tree.code !== 0)
      return;
    const commit = await git(this.root, ["commit-tree", tree.out, "-m", "easydev snapshot"], { ...env, GIT_AUTHOR_NAME: "easydev", GIT_AUTHOR_EMAIL: "easydev@local", GIT_COMMITTER_NAME: "easydev", GIT_COMMITTER_EMAIL: "easydev@local" });
    if (commit.code === 0) {
      this.stack.push(commit.out);
      this.redoStack = [];
      return commit.out;
    }
    return;
  }
  async restore(hash) {
    const env = this.indexEnv();
    const read = await git(this.root, ["read-tree", hash], env);
    if (read.code !== 0)
      return false;
    const checkout = await git(this.root, ["checkout-index", "-f", "-a"], env);
    return checkout.code === 0;
  }
  async undo() {
    const current = this.stack.pop();
    if (!current)
      return false;
    const prev = this.stack[this.stack.length - 1];
    if (!prev) {
      this.stack.push(current);
      return false;
    }
    this.redoStack.push(current);
    return this.restore(prev);
  }
  async redo() {
    const next = this.redoStack.pop();
    if (!next)
      return false;
    this.stack.push(next);
    return this.restore(next);
  }
  async diff(hash) {
    if (!await isGitRepo(this.root))
      return "";
    const tracked = await git(this.root, ["diff", hash ?? "HEAD"]);
    let out = tracked.code === 0 ? tracked.out : (await git(this.root, ["diff"])).out;
    if (!hash) {
      const untracked = (await git(this.root, ["ls-files", "--others", "--exclude-standard"])).out.split(`
`).filter(Boolean).slice(0, 50);
      for (const file of untracked) {
        let body = "";
        try {
          const text = await Bun.file(join12(this.root, file)).text();
          body = text.split(`
`).slice(0, 200).map((l) => "+" + l).join(`
`);
        } catch {
          body = "+(binary or unreadable)";
        }
        out += `${out ? `
` : ""}diff --git a/${file} b/${file}
new file
--- /dev/null
+++ b/${file}
${body}`;
      }
    }
    return out;
  }
}
async function initAgentsFile(root) {
  const path = join12(root, "AGENTS.md");
  if (existsSync9(path))
    return "AGENTS.md already exists";
  const files = existsSync9(join12(root, "package.json")) ? "Node/Bun project (package.json present)." : "See README for project overview.";
  await Bun.write(path, `# AGENTS.md

${files}

## Commands
- Test: (fill in)
- Build: (fill in)

## Conventions
- Match existing code style.
- Run tests before finishing.
`);
  return `Created ${path}`;
}
var init_snapshot = __esm(() => {
  init_config();
});

// packages/core/src/engine.ts
class Engine2 {
  root;
  config;
  store = new Store;
  agents;
  plugins = [];
  mcpClients = [];
  mcpTools = [];
  lsp;
  snapshots;
  todos = new Map;
  constructor(root, config) {
    this.root = root;
    this.config = config ?? loadConfig(root);
    this.agents = loadAgents(root, this.config);
    this.lsp = new LspManager(root, this.config);
    this.snapshots = new Snapshots(root);
  }
  async init() {
    this.plugins = await loadPlugins(this.root, this.config);
    for (const p of this.plugins)
      if (p.hooks.config)
        this.config = p.hooks.config(this.config);
    const mcp = await loadMcpTools(this.config);
    this.mcpTools = mcp.tools;
    this.mcpClients = mcp.clients;
  }
  close() {
    for (const c of this.mcpClients)
      c.close();
    this.lsp.close();
  }
  agent(name = "build") {
    const found = this.agents.find((a) => a.name === name);
    if (!found)
      throw new Error(`Unknown agent "${name}". Available: ${this.agents.map((a) => a.name).join(", ")}`);
    return found;
  }
  toolsFor(agent) {
    const all = [...builtinTools(), ...this.mcpTools, ...this.plugins.flatMap((p) => p.tools ?? [])];
    return all.filter((t) => {
      if (this.config.tools?.[t.name] === false)
        return false;
      if (agent.tools?.[t.name] === false)
        return false;
      return true;
    });
  }
  defaultModel(agent, session) {
    return session?.model ?? agent.model ?? this.config.model ?? "easydev/easydev-free-code";
  }
  async prompt(sessionID, text, opts = {}) {
    const session = this.store.getSession(sessionID);
    if (!session)
      throw new Error(`Session not found: ${sessionID}`);
    const agent = this.agent(opts.agent ?? session.agent);
    const modelRef = opts.model ?? this.defaultModel(agent, session);
    const emit = (type, data) => {
      opts.onEvent?.({ type, sessionID, data });
      for (const p of this.plugins)
        p.hooks.event?.({ type, data });
    };
    for (const p of this.plugins)
      if (p.hooks["chat.message"])
        text = await p.hooks["chat.message"](text);
    await this.snapshots.track();
    this.store.addMessage(sessionID, "user", text);
    if (session.title === "New session")
      this.store.updateSession(sessionID, { title: await this.makeTitle(text) });
    await this.maybeCompact(sessionID, modelRef, emit);
    const skills = discoverSkills(this.root);
    const system = [
      agent.prompt,
      loadContextFiles(this.root, this.config),
      repoMap(this.root, walk(this.root)),
      skills.length ? `Available skills (load with skill tool): ${skills.map((s) => `${s.name} — ${s.description}`).join("; ")}` : ""
    ].filter(Boolean).join(`

`);
    const history = [
      { role: "system", content: system },
      ...this.store.messages(sessionID).map((m) => ({
        role: m.role,
        content: m.content,
        toolCalls: m.toolCalls?.calls,
        toolCallID: m.toolCalls?.id,
        name: m.toolCalls?.name
      }))
    ];
    if (opts.images?.length)
      history[history.length - 1].images = opts.images;
    const rules = { ...agent.permission, ...this.config.permission ?? {} };
    const gate = new PermissionGate(rules, this.root, opts.auto ? async () => "always" : async (tool, target, detail) => {
      for (const p of this.plugins) {
        const verdict = await p.hooks["permission.ask"]?.(tool, target);
        if (verdict === "allow")
          return "once";
        if (verdict === "deny")
          return "reject";
      }
      emit("permission.asked", { tool, target, detail });
      return opts.ask ? opts.ask(tool, target, detail) : "reject";
    }, opts.signal);
    if (!this.todos.has(sessionID))
      this.todos.set(sessionID, this.store.getTodos(sessionID));
    const tools = this.toolsFor(agent);
    const ctx = {
      root: this.root,
      gate,
      sessionID,
      todos: this.todos.get(sessionID),
      signal: opts.signal,
      askQuestion: opts.askQuestion,
      onEvent: (type, data) => {
        if (type === "todo.updated")
          this.store.setTodos(sessionID, data);
        emit(type, data);
      },
      loadSkill: async (name) => {
        const skill = skills.find((s) => s.name === name);
        if (!skill)
          throw new Error(`Skill not found: ${name}. Available: ${skills.map((s) => s.name).join(", ")}`);
        return skill.content;
      },
      lsp: (op, args) => this.lsp.request(op, args),
      runTask: async (subagent, promptText) => {
        const child = this.store.createSession(this.root, subagent, modelRef, sessionID);
        emit("session.child", { childID: child.id, agent: subagent });
        const result = await this.prompt(child.id, promptText, { ...opts, agent: subagent });
        return result.content;
      }
    };
    const llm = new LLM(modelRef, this.config);
    const modelInfo = findModel(loadProviders(), modelRef)?.model;
    let finalContent = "";
    for (let step = 0;step < 50; step++) {
      if (opts.signal?.aborted)
        throw new Error("Interrupted");
      const result = await llm.chat(history, tools, (token) => emit("message.token", { token }), { temperature: agent.temperature, signal: opts.signal });
      const cost = modelInfo ? costOf(modelInfo, result.inputTokens, result.outputTokens) : 0;
      const fresh = this.store.getSession(sessionID);
      this.store.updateSession(sessionID, {
        cost: fresh.cost + cost,
        inputTokens: fresh.inputTokens + result.inputTokens,
        outputTokens: fresh.outputTokens + result.outputTokens
      });
      history.push({ role: "assistant", content: result.content, toolCalls: result.toolCalls });
      this.store.addMessage(sessionID, "assistant", result.content, result.toolCalls.length ? { calls: result.toolCalls } : undefined);
      if (!result.toolCalls.length) {
        finalContent = result.content;
        break;
      }
      for (const call of result.toolCalls) {
        if (opts.signal?.aborted)
          throw new Error("Interrupted");
        emit("tool.called", call);
        const tool = tools.find((t) => t.name === call.name);
        let output;
        try {
          if (!tool)
            throw new Error(`Unknown tool: ${call.name}`);
          const parsed = tool.schema.safeParse(call.args);
          if (!parsed.success)
            throw new Error(`Invalid args for ${call.name}: ${parsed.error.issues.map((i) => i.message).join("; ")}`);
          for (const p of this.plugins)
            await p.hooks["tool.execute.before"]?.(call.name, call.args);
          output = await tool.execute(call.args, ctx);
          for (const p of this.plugins)
            await p.hooks["tool.execute.after"]?.(call.name, output);
          if (["write", "edit", "multiedit"].includes(call.name) && typeof call.args.filePath === "string")
            await formatFile(this.root, call.args.filePath, this.config);
        } catch (e) {
          output = `Error: ${e.message}`;
        }
        emit("tool.result", { id: call.id, name: call.name, output: output.slice(0, 2000) });
        history.push({ role: "tool", content: output, toolCallID: call.id, name: call.name });
        this.store.addMessage(sessionID, "tool", output, { id: call.id, name: call.name });
      }
    }
    await this.snapshots.track();
    emit("session.idle", {});
    return { content: finalContent, session: this.store.getSession(sessionID) };
  }
  async makeTitle(text) {
    const fallback = text.split(`
`)[0].slice(0, 60);
    if (!this.config.small_model)
      return fallback;
    try {
      const llm = new LLM(this.config.small_model, this.config);
      const r = await llm.chat([{ role: "user", content: `Title (max 6 words) for: ${text.slice(0, 500)}` }], []);
      return r.content.trim().slice(0, 60) || fallback;
    } catch {
      return fallback;
    }
  }
  async compact(sessionID, modelRef) {
    const msgs = this.store.messages(sessionID);
    if (msgs.length < 4)
      return "Nothing to compact";
    const transcript = msgs.map((m) => `${m.role}: ${m.content}`).join(`
`).slice(0, 60000);
    let summary;
    try {
      const llm = new LLM(modelRef ?? this.config.small_model ?? this.config.model ?? "easydev/easydev-free-code", this.config);
      summary = (await llm.chat([{ role: "user", content: `Summarize this coding session, keeping decisions, files changed and open tasks:
${transcript}` }], [])).content;
    } catch {
      summary = transcript.slice(0, 2000);
    }
    const session = this.store.getSession(sessionID);
    const fresh = this.store.createSession(session.directory, session.agent, session.model, session.parentID);
    this.store.updateSession(fresh.id, { title: session.title });
    this.store.addMessage(fresh.id, "system", `Compacted summary of previous session:
${summary}`);
    return fresh.id;
  }
  async maybeCompact(sessionID, modelRef, emit) {
    if (this.config.compaction?.auto === false)
      return;
    const context = findModel(loadProviders(), modelRef)?.model.context ?? 128000;
    const chars = this.store.messages(sessionID).reduce((n, m) => n + m.content.length, 0);
    if (chars / 4 > context * (this.config.compaction?.threshold ?? 0.85)) {
      const newID = await this.compact(sessionID, modelRef);
      emit("session.compacted", { newSessionID: newID });
    }
  }
}
var init_engine = __esm(() => {
  init_agents();
  init_config();
  init_extensions();
  init_llm();
  init_lsp();
  init_mcp();
  init_permissions();
  init_providers();
  init_session();
  init_snapshot();
  init_tools();
});

// packages/core/src/doctor.ts
import { existsSync as existsSync15 } from "node:fs";
import { join as join19 } from "node:path";
function redactConfig2(value, key = "") {
  if (typeof value === "string")
    return SECRET_KEY2.test(key) && value ? "***" : value;
  if (Array.isArray(value))
    return value.map((v) => redactConfig2(v, key));
  if (value && typeof value === "object")
    return Object.fromEntries(Object.entries(value).map(([k, v]) => [k, redactConfig2(v, k)]));
  return value;
}
function effectivePermissions2(cwd, agentName = "build", config) {
  const cfg = config ?? loadConfig(cwd);
  const agent = loadAgents(cwd, cfg).find((a) => a.name === agentName);
  if (!agent)
    throw new Error(`Unknown agent "${agentName}". Run \`easydev agent list\`.`);
  return { agent: agent.name, rules: { ...agent.permission, ...cfg.permission ?? {} } };
}
async function collectDoctorReport2(cwd) {
  const checks = [];
  const add = (name, status, detail) => checks.push({ name, status, detail });
  add("bun", "ok", `Bun ${process.versions.bun ?? "(not running under Bun)"} on ${process.platform}/${process.arch}`);
  add("git", Bun.which("git") ? "ok" : "warn", Bun.which("git") ? "git found (snapshots/diff available)" : "git not found — snapshots, undo/redo and /diff need it");
  add("ripgrep", Bun.which("rg") ? "ok" : "warn", Bun.which("rg") ? "rg found (fast grep)" : "rg not found — grep tool falls back to a slower scan");
  const inGit = await isGitRepo(cwd);
  add("project", inGit ? "ok" : "warn", `${cwd}${inGit ? " (git repo)" : " (not a git repo)"}`);
  add("instructions", existsSync15(join19(cwd, "AGENTS.md")) || existsSync15(join19(cwd, "CLAUDE.md")) ? "ok" : "warn", existsSync15(join19(cwd, "AGENTS.md")) ? "AGENTS.md present" : existsSync15(join19(cwd, "CLAUDE.md")) ? "CLAUDE.md present" : "no AGENTS.md — run /init in the TUI");
  let config;
  try {
    config = loadConfig(cwd);
    add("config", "ok", `config loads (global ${configDir()}, project easydev.json/.easydev/)`);
  } catch (e) {
    add("config", "fail", e.message);
  }
  if (config) {
    const providers = loadProviders();
    const auth = loadAuth2();
    const connected = providers.filter((p) => auth[p.id] || p.env.some((e) => process.env[e])).map((p) => p.id);
    const model = config.model ?? "mock/mock-1 (default)";
    add("model", config.model ? "ok" : "warn", `model: ${model}${config.small_model ? `, small_model: ${config.small_model}` : ""}`);
    add("providers", connected.length ? "ok" : "warn", connected.length ? `${connected.length} provider(s) with credentials: ${connected.slice(0, 8).join(", ")}` : "no provider credentials — `easydev auth login <provider>` or set an API-key env var (mock/local providers still work)");
    const agents = loadAgents(cwd, config);
    add("agents", "ok", agents.map((a) => `${a.name} (${a.mode})`).join(", "));
    const skills = discoverSkills(cwd);
    add("skills", "ok", skills.length ? skills.map((s) => s.name).join(", ") : "none discovered (.easydev/skill, .claude/skills, .agents/skills)");
    const commands = loadCommands(cwd, config);
    add("commands", "ok", commands.map((c) => `/${c.name}`).join(" ") || "none");
    const mcp = Object.entries(config.mcp ?? {});
    add("mcp", "ok", mcp.length ? mcp.map(([n, c]) => `${n} (${c.type}${c.enabled === false ? ", disabled" : ""})`).join(", ") : "no MCP servers configured");
    add("lsp", config.lsp === false ? "warn" : "ok", config.lsp === false ? "disabled in config" : "enabled (servers must be installed by you; no auto-download)");
    add("permissions", "ok", `build agent rules: ${JSON.stringify(effectivePermissions2(cwd, "build", config).rules)}`);
  }
  add("data", "ok", `sessions/credentials under ${dataDir()}`);
  return { directory: cwd, ok: !checks.some((c) => c.status === "fail"), checks };
}
function formatDoctorReport2(report) {
  const icon = { ok: "✓", warn: "!", fail: "✗" };
  return [
    `Easy Dev doctor — ${report.directory}`,
    ...report.checks.map((c) => `${icon[c.status]} ${c.name}: ${c.detail}`),
    report.ok ? "No blocking problems found." : "Blocking problems found (✗ above)."
  ].join(`
`);
}
var SECRET_KEY2;
var init_doctor = __esm(() => {
  init_agents();
  init_auth();
  init_config();
  init_extensions();
  init_providers();
  init_snapshot();
  SECRET_KEY2 = /(api[_-]?key|token|secret|password|authorization|credential)/i;
});

// packages/server/src/index.ts
import { existsSync as existsSync16, readFileSync as readFileSync12, readdirSync as readdirSync6, statSync as statSync3 } from "node:fs";
import { join as join20, relative as relative3, resolve as resolve4, sep as sep4 } from "node:path";
function openApiSpec() {
  const paths = {};
  for (const [path, methods] of Object.entries({
    "/global/health": ["get"],
    "/health": ["get"],
    "/git/status": ["get"],
    "/git/diff": ["get"],
    "/git/branches": ["get"],
    "/git/commit": ["post"],
    "/git/push": ["post"],
    "/file/tree": ["get"],
    "/file/read": ["get"],
    "/find/grep": ["get"],
    "/find/glob": ["get"],
    "/terminal/exec": ["post"],
    "/session": ["get", "post"],
    "/session/{id}": ["get", "delete", "patch"],
    "/session/{id}/abort": ["post"],
    "/config/provider": ["post"],
    "/session/{id}/message": ["get", "post"],
    "/session/{id}/fork": ["post"],
    "/session/{id}/share": ["post", "delete"],
    "/session/{id}/compact": ["post"],
    "/session/{id}/export": ["get"],
    "/agent": ["get"],
    "/provider": ["get"],
    "/config": ["get"],
    "/command": ["get"],
    "/file": ["get"],
    "/find/file": ["get"],
    "/permission": ["get"],
    "/permission/{id}": ["post"],
    "/session/{id}/diff": ["get"],
    "/event": ["get"],
    "/stats": ["get"]
  }))
    paths[path] = Object.fromEntries(methods.map((m) => [m.replace("/", ""), { summary: `${m.toUpperCase()} ${path}`, responses: { 200: { description: "OK" } } }]));
  return { openapi: "3.1.0", info: { title: "Easy Dev Server", version: "0.1.0" }, paths };
}
async function startServer(opts) {
  const engine = new Engine2(opts.directory);
  await engine.init();
  const listeners = new Set;
  const broadcast = (type, sessionID, data) => {
    const line = `event: ${type}
data: ${JSON.stringify({ type, sessionID, data })}

`;
    for (const l of listeners)
      l(line);
  };
  const password = opts.password ?? engine.config.server?.password ?? process.env.EASYDEV_SERVER_PASSWORD;
  const hostname = opts.hostname ?? engine.config.server?.hostname ?? "127.0.0.1";
  if (!password && !["127.0.0.1", "localhost", "::1"].includes(hostname) && process.env.EASYDEV_ALLOW_INSECURE !== "1")
    throw new Error(`Refusing to bind ${hostname} without a password: set EASYDEV_SERVER_PASSWORD (or EASYDEV_ALLOW_INSECURE=1 if you really mean it).`);
  const cors = {
    "access-control-allow-origin": "*",
    "access-control-allow-methods": "GET,POST,PUT,PATCH,DELETE,OPTIONS",
    "access-control-allow-headers": "content-type,authorization"
  };
  const json = (data, status = 200) => new Response(JSON.stringify(data), { status, headers: { "content-type": "application/json; charset=utf-8", ...cors } });
  const pendingPermissions = new Map;
  const activeRuns = new Map;
  const abortSession = (sessionID) => {
    const controller = activeRuns.get(sessionID);
    for (const entry of [...pendingPermissions.values()])
      if (entry.sessionID === sessionID) {
        pendingPermissions.delete(entry.id);
        entry.resolve("reject");
      }
    if (!controller)
      return false;
    controller.abort();
    broadcast("session.abort", sessionID, {});
    return true;
  };
  const askPermission = (sessionID) => (tool, target, detail) => new Promise((resolve) => {
    const id = "perm_" + Math.random().toString(36).slice(2, 10) + Date.now().toString(36);
    const entry = { id, sessionID, tool, target, detail, created: Date.now(), resolve };
    pendingPermissions.set(id, entry);
    broadcast("permission.request", sessionID, { id, tool, target, detail });
    setTimeout(() => {
      if (pendingPermissions.delete(id)) {
        broadcast("permission.resolved", sessionID, { id, reply: "reject", timeout: true });
        resolve("reject");
      }
    }, 5 * 60000);
  });
  const webHtml = () => {
    const path = join20(import.meta.dir, "../../web/src/index.html");
    return existsSync16(path) ? readFileSync12(path, "utf8") : "<h1>Easy Dev</h1>";
  };
  const VERSION = "0.1.0";
  const checkPerm = async (tool, target, auto = false) => {
    const decision = evaluate({ ...BUILD_PERMISSIONS, ...engine.config.permission ?? {} }, tool, target);
    if (decision === "deny")
      return false;
    if (decision === "allow" || auto)
      return true;
    return await askPermission("server")(tool, target) !== "reject";
  };
  const safePath = (rel) => {
    const root = resolve4(opts.directory);
    const abs = resolve4(root, rel || ".");
    return abs === root || abs.startsWith(root + sep4) ? abs : null;
  };
  const run = async (argv, timeoutMs = 120000) => {
    const proc = Bun.spawn(argv, { cwd: opts.directory, stdout: "pipe", stderr: "pipe" });
    const timer = setTimeout(() => proc.kill(), timeoutMs);
    const [stdout, stderr, code] = await Promise.all([new Response(proc.stdout).text(), new Response(proc.stderr).text(), proc.exited]);
    clearTimeout(timer);
    return { stdout, stderr, code };
  };
  const git = (args) => run(["git", ...args]);
  const server = Bun.serve({
    port: opts.port ?? engine.config.server?.port ?? 4096,
    hostname,
    idleTimeout: 120,
    async fetch(req) {
      const url = new URL(req.url);
      const path = url.pathname;
      if (req.method === "OPTIONS")
        return new Response(null, { status: 204, headers: cors });
      if (password && path !== "/global/health" && path !== "/health") {
        const auth = req.headers.get("authorization") ?? "";
        const ok = auth === `Bearer ${password}` || auth === `Basic ${btoa(`easydev:${password}`)}`;
        if (!ok)
          return json({ error: "unauthorized" }, 401);
      }
      try {
        if (path === "/" && opts.web)
          return new Response(webHtml(), { headers: { "content-type": "text/html", ...cors } });
        if (path === "/health")
          return json({ ok: true, healthy: true, version: VERSION });
        if (path === "/global/health")
          return json({ ok: true, healthy: true, version: VERSION });
        if (path === "/doc")
          return json(openApiSpec());
        if (path === "/event") {
          let listener;
          const stream = new ReadableStream({
            start(controller) {
              listener = (line) => {
                try {
                  controller.enqueue(new TextEncoder().encode(line));
                } catch {}
              };
              listeners.add(listener);
              controller.enqueue(new TextEncoder().encode(`event: server.connected
data: {}

`));
            },
            cancel() {
              listeners.delete(listener);
            }
          });
          return new Response(stream, { headers: { "content-type": "text/event-stream", "cache-control": "no-cache", ...cors } });
        }
        if (path === "/agent")
          return json(engine.agents);
        if (path === "/provider")
          return json(loadProviders().filter((p) => !(engine.config.disabled_providers ?? []).includes(p.id)));
        if (path === "/config")
          return json(redactConfig2(engine.config));
        if (path === "/config/provider" && req.method === "POST") {
          const b = await req.json().catch(() => ({}));
          const k = b.apiKey ?? b.key;
          if (!b.provider || !k)
            return json({ error: "provider and apiKey required" }, 400);
          setCredential2(b.provider, { type: "api", key: k });
          return json({ ok: true, provider: b.provider });
        }
        if (path === "/command")
          return json(loadCommands(opts.directory, engine.config));
        if (path === "/stats")
          return json(engine.store.stats());
        if (path === "/file" || path === "/find/file") {
          await Promise.resolve().then(() => init_tools());
          const query = url.searchParams.get("query") ?? "";
          return json(walk(opts.directory).filter((f) => f.includes(query)).slice(0, 200));
        }
        if (path === "/file/tree" && req.method === "GET") {
          const rel = url.searchParams.get("path") ?? ".";
          const abs = safePath(rel);
          if (!abs)
            return json({ error: "path outside project root" }, 403);
          if (!existsSync16(abs) || !statSync3(abs).isDirectory())
            return json({ error: `not a directory: ${rel}` }, 404);
          const maxDepth = Math.min(6, Math.max(1, Number(url.searchParams.get("depth") ?? 2) || 2));
          await Promise.resolve().then(() => init_tools());
          const patterns = gitignorePatterns(opts.directory);
          const build = (dir, depth) => {
            let names = [];
            try {
              names = readdirSync6(dir).sort();
            } catch {
              return [];
            }
            const out = [];
            for (const name of names) {
              const full = join20(dir, name);
              const r = relative3(resolve4(opts.directory), full).split(sep4).join("/");
              if (isIgnored(r, patterns))
                continue;
              try {
                const st = statSync3(full);
                if (st.isDirectory())
                  out.push({ name, path: r, type: "directory", ...depth < maxDepth ? { children: build(full, depth + 1) } : {} });
                else
                  out.push({ name, path: r, type: "file", size: st.size });
              } catch {}
              if (out.length >= 1000)
                break;
            }
            return out.sort((a, b) => a.type === b.type ? a.name.localeCompare(b.name) : a.type === "directory" ? -1 : 1);
          };
          return json({ path: rel, entries: build(abs, 1) });
        }
        if (path === "/file/read" && req.method === "GET") {
          const rel = url.searchParams.get("path") ?? "";
          if (!rel)
            return json({ error: "path required" }, 400);
          const abs = safePath(rel);
          if (!abs)
            return json({ error: "path outside project root" }, 403);
          if (!await checkPerm("read", rel, true))
            return json({ error: `permission denied: read ${rel}` }, 403);
          if (!existsSync16(abs) || !statSync3(abs).isFile())
            return json({ error: `file not found: ${rel}` }, 404);
          const size = statSync3(abs).size;
          if (size > 1048576)
            return json({ error: `file too large (${size} bytes): ${rel}` }, 413);
          const buf = readFileSync12(abs);
          if (buf.includes(0))
            return json({ error: `binary file: ${rel}` }, 415);
          const lines = buf.toString("utf8").split(`
`);
          const offset = Math.max(1, Number(url.searchParams.get("offset") ?? 1) || 1);
          const limit = Math.min(5000, Number(url.searchParams.get("limit") ?? 2000) || 2000);
          return json({
            path: rel,
            size,
            totalLines: lines.length,
            offset,
            content: lines.slice(offset - 1, offset - 1 + limit).join(`
`)
          });
        }
        if (path === "/find/glob" && req.method === "GET") {
          const pattern = url.searchParams.get("pattern") ?? "";
          if (!pattern)
            return json({ error: "pattern required" }, 400);
          await Promise.resolve().then(() => init_tools());
          const re = new RegExp("^" + pattern.split("**/").map((part) => part.split("*").map((x) => x.replace(/[.+^${}()|[\]\\]/g, "\\$&")).join("[^/]*")).join("(?:.*/)?") + "$");
          return json({ pattern, files: walk(opts.directory).filter((f) => re.test(f)).slice(0, 500) });
        }
        if (path === "/find/grep" && req.method === "GET") {
          const pattern = url.searchParams.get("pattern") ?? "";
          if (!pattern)
            return json({ error: "pattern required" }, 400);
          let re;
          try {
            re = new RegExp(pattern);
          } catch (e) {
            return json({ error: `invalid regex: ${e.message}` }, 400);
          }
          const sub = url.searchParams.get("path") ?? ".";
          if (!safePath(sub))
            return json({ error: "path outside project root" }, 403);
          const include = url.searchParams.get("include");
          await Promise.resolve().then(() => init_tools());
          const hits = [];
          for (const f of walk(opts.directory)) {
            if (hits.length >= 200)
              break;
            if (sub !== "." && f !== sub && !f.startsWith(sub.replace(/\/$/, "") + "/"))
              continue;
            if (include && !f.endsWith(include.replace(/^\*/, "")))
              continue;
            try {
              const text = readFileSync12(join20(opts.directory, f), "utf8");
              if (text.includes("\x00"))
                continue;
              text.split(`
`).forEach((l, i) => {
                if (hits.length < 200 && re.test(l))
                  hits.push({ file: f, line: i + 1, text: l.trim().slice(0, 300) });
              });
            } catch {}
          }
          return json({ pattern, matches: hits });
        }
        if (path === "/git/status" && req.method === "GET") {
          const r = await git(["status", "--porcelain=v1", "-b"]);
          if (r.code !== 0)
            return json({ error: r.stderr.trim() || "not a git repository" }, 400);
          const lines = r.stdout.split(`
`).filter(Boolean);
          const head = lines[0]?.startsWith("## ") ? lines.shift().slice(3) : "";
          const [branchPart, tracking] = head.split("...");
          const files = lines.map((l) => ({
            status: l.slice(0, 2).trim() || "?",
            index: l[0],
            worktree: l[1],
            path: l.slice(3).includes(" -> ") ? l.slice(3).split(" -> ")[1] : l.slice(3)
          }));
          return json({
            branch: branchPart?.split(" ")[0] ?? null,
            upstream: tracking?.split(" ")[0] ?? null,
            clean: files.length === 0,
            files
          });
        }
        if (path === "/git/diff" && req.method === "GET") {
          const args = ["diff"];
          if (url.searchParams.get("staged") === "1")
            args.push("--cached");
          const p = url.searchParams.get("path");
          if (p) {
            if (!safePath(p))
              return json({ error: "path outside project root" }, 403);
            args.push("--", p);
          }
          const r = await git(args);
          if (r.code !== 0)
            return json({ error: r.stderr.trim() || "git diff failed" }, 400);
          return json({ diff: r.stdout.slice(0, 200000), truncated: r.stdout.length > 200000 });
        }
        if (path === "/git/branches" && req.method === "GET") {
          const r = await git(["branch", "--format=%(refname:short)%09%(HEAD)%09%(upstream:short)"]);
          if (r.code !== 0)
            return json({ error: r.stderr.trim() || "not a git repository" }, 400);
          const branches = r.stdout.split(`
`).filter(Boolean).map((l) => {
            const [name, head, upstream] = l.split("\t");
            return { name, current: head === "*", upstream: upstream || null };
          });
          return json({ branches, current: branches.find((b) => b.current)?.name ?? null });
        }
        if (path === "/git/commit" && req.method === "POST") {
          const body = await req.json().catch(() => ({}));
          if (!body.message?.trim())
            return json({ error: "message required" }, 400);
          if (!await checkPerm("bash", `git commit -m ${body.message}`, body.auto))
            return json({ error: "permission denied: git commit" }, 403);
          if (body.all) {
            const add = await git(["add", "-A"]);
            if (add.code !== 0)
              return json({ error: add.stderr.trim() }, 400);
          }
          const r = await git(["commit", "-m", body.message]);
          if (r.code !== 0)
            return json({ error: (r.stdout + r.stderr).trim() || "git commit failed" }, 400);
          const hash = (await git(["rev-parse", "--short", "HEAD"])).stdout.trim();
          return json({ ok: true, hash, output: r.stdout.trim() });
        }
        if (path === "/git/push" && req.method === "POST") {
          const body = await req.json().catch(() => ({}));
          const remote = body.remote ?? "origin";
          if (!/^[\w][\w./-]*$/.test(remote) || body.branch && !/^[\w][\w./-]*$/.test(body.branch))
            return json({ error: "invalid remote/branch" }, 400);
          if (!await checkPerm("bash", `git push ${remote}${body.branch ? " " + body.branch : ""}`, body.auto))
            return json({ error: "permission denied: git push" }, 403);
          const branch = body.branch ?? (await git(["branch", "--show-current"])).stdout.trim();
          if (!branch)
            return json({ error: "no current branch (detached HEAD); pass branch" }, 400);
          const r = await run(["git", "push", "-u", remote, branch], 300000);
          if (r.code !== 0)
            return json({ error: (r.stderr + r.stdout).trim() || "git push failed" }, 400);
          return json({ ok: true, output: (r.stderr + r.stdout).trim() });
        }
        if (path === "/terminal/exec" && req.method === "POST") {
          const body = await req.json().catch(() => ({}));
          if (!body.command?.trim())
            return json({ error: "command required" }, 400);
          if (!await checkPerm("bash", body.command, body.auto))
            return json({ error: `permission denied: ${body.command}` }, 403);
          const timeoutMs = Math.min(600000, Math.max(1000, body.timeout ?? 120000));
          if (url.searchParams.get("stream") === "0") {
            const r = await run(shellArgv(body.command), timeoutMs);
            return json({ code: r.code, stdout: r.stdout.slice(0, 200000), stderr: r.stderr.slice(0, 200000) });
          }
          const proc = Bun.spawn(shellArgv(body.command), { cwd: opts.directory, stdout: "pipe", stderr: "pipe" });
          const timer = setTimeout(() => proc.kill(), timeoutMs);
          const enc = new TextEncoder;
          const stream = new ReadableStream({
            async start(controller) {
              const send = (event, data) => {
                try {
                  controller.enqueue(enc.encode(`event: ${event}
data: ${JSON.stringify(data)}

`));
                } catch {}
              };
              const pump = async (src, event) => {
                const reader = src.getReader();
                const dec = new TextDecoder;
                for (;; ) {
                  const { done, value } = await reader.read();
                  if (done)
                    break;
                  send(event, { text: dec.decode(value, { stream: true }) });
                }
              };
              try {
                await Promise.all([pump(proc.stdout, "stdout"), pump(proc.stderr, "stderr")]);
                send("exit", { code: await proc.exited });
              } catch (e) {
                send("error", { message: e.message });
              }
              clearTimeout(timer);
              try {
                controller.close();
              } catch {}
            },
            cancel() {
              clearTimeout(timer);
              proc.kill();
            }
          });
          return new Response(stream, { headers: { "content-type": "text/event-stream", "cache-control": "no-cache", ...cors } });
        }
        if (path === "/session" && req.method === "GET")
          return json(engine.store.listSessions(opts.directory));
        if (path === "/session" && req.method === "POST") {
          const body = await req.json().catch(() => ({}));
          const session = engine.store.createSession(opts.directory, body.agent ?? "build", body.model);
          if (body.title)
            engine.store.updateSession(session.id, { title: body.title });
          return json(engine.store.getSession(session.id), 201);
        }
        const shareMatch = path.match(/^\/share\/([\w-]+)$/);
        if (shareMatch) {
          const session = engine.store.sharedSession(shareMatch[1]);
          if (!session)
            return json({ error: "share not found" }, 404);
          return json({ session, messages: engine.store.messages(session.id) });
        }
        const m = path.match(/^\/session\/([\w-]+)(\/(\w+))?$/);
        if (m) {
          const id = m[1], sub = m[3];
          const session = engine.store.getSession(id);
          if (!session)
            return json({ error: "session not found" }, 404);
          if (!sub && req.method === "GET")
            return json(session);
          if (!sub && req.method === "DELETE") {
            engine.store.deleteSession(id);
            return json({ deleted: true });
          }
          if (!sub && (req.method === "PATCH" || req.method === "PUT")) {
            const b = await req.json().catch(() => ({}));
            if (b.title)
              engine.store.updateSession(id, { title: b.title });
            return json(engine.store.getSession(id));
          }
          if (sub === "abort") {
            const aborted = abortSession(id);
            return json({ ok: true, aborted });
          }
          if (sub === "message" && req.method === "GET")
            return json(engine.store.messages(id));
          if (sub === "message" && req.method === "POST") {
            const body = await req.json();
            const text = body.text ?? (body.parts ?? []).filter((p) => p.type === "text").map((p) => p.text).join(`
`);
            if (!text)
              return json({ error: "text required" }, 400);
            const controller = new AbortController;
            activeRuns.set(id, controller);
            try {
              const result = await engine.prompt(id, text, {
                agent: body.agent,
                model: body.model,
                auto: body.auto ?? true,
                ask: askPermission(id),
                signal: controller.signal,
                onEvent: (e) => broadcast(e.type, e.sessionID, e.data)
              });
              return json({ content: result.content, session: result.session });
            } catch (e) {
              if (controller.signal.aborted)
                return json({ content: "", aborted: true, session: engine.store.getSession(id) });
              throw e;
            } finally {
              if (activeRuns.get(id) === controller)
                activeRuns.delete(id);
            }
          }
          if (sub === "fork") {
            const body = await req.json().catch(() => ({}));
            return json(engine.store.fork(id, body.messageID));
          }
          if (sub === "share" && req.method === "POST")
            return json({ shareID: engine.store.share(id), url: `/share/${engine.store.getSession(id)?.shareID}` });
          if (sub === "share" && req.method === "DELETE") {
            engine.store.unshare(id);
            return json({ unshared: true });
          }
          if (sub === "compact")
            return json({ sessionID: await engine.compact(id) });
          if (sub === "export")
            return new Response(engine.store.exportSession(id, url.searchParams.get("format") === "markdown" ? "markdown" : "json"), { headers: cors });
          if (sub === "undo")
            return json({ ok: await engine.snapshots.undo() });
          if (sub === "redo")
            return json({ ok: await engine.snapshots.redo() });
          if (sub === "diff")
            return json({ diff: await engine.snapshots.diff() });
        }
        if (path === "/permission" && req.method === "GET")
          return json([...pendingPermissions.values()].map(({ resolve: _r, ...rest }) => rest));
        const permMatch = path.match(/^\/permission\/([\w-]+)$/);
        if (permMatch && req.method === "POST") {
          const body = await req.json().catch(() => ({}));
          const reply = body.reply === "once" || body.reply === "always" ? body.reply : "reject";
          const entry = pendingPermissions.get(permMatch[1]);
          if (!entry)
            return json({ error: "permission request not found (already answered or timed out)" }, 404);
          pendingPermissions.delete(entry.id);
          broadcast("permission.resolved", entry.sessionID, { id: entry.id, reply });
          entry.resolve(reply);
          return json({ ok: true, id: entry.id, reply });
        }
        if (path === "/acp" && req.method === "POST") {
          const rpc = await req.json();
          const reply = (result) => json({ jsonrpc: "2.0", id: rpc.id, result });
          if (rpc.method === "initialize")
            return reply({ protocolVersion: 1, agentCapabilities: { loadSession: true }, agentInfo: { name: "easydev", version: "0.1.0" } });
          if (rpc.method === "session/new") {
            const s = engine.store.createSession(opts.directory);
            return reply({ sessionId: s.id });
          }
          if (rpc.method === "session/cancel")
            return reply({ cancelled: abortSession(String(rpc.params?.sessionId)) });
          if (rpc.method === "session/prompt") {
            const parts = rpc.params?.prompt ?? [];
            const sid = String(rpc.params?.sessionId);
            const controller = new AbortController;
            activeRuns.set(sid, controller);
            try {
              const result = await engine.prompt(sid, parts.map((p) => p.text ?? "").join(`
`), { auto: true, signal: controller.signal });
              return reply({ stopReason: "end_turn", content: result.content });
            } catch (e) {
              if (controller.signal.aborted)
                return reply({ stopReason: "cancelled", content: "" });
              throw e;
            } finally {
              if (activeRuns.get(sid) === controller)
                activeRuns.delete(sid);
            }
          }
          return json({ jsonrpc: "2.0", id: rpc.id, error: { code: -32601, message: `method not found: ${rpc.method}` } });
        }
        return json({ error: `not found: ${path}` }, 404);
      } catch (e) {
        return json({ error: e.message }, 500);
      }
    }
  });
  return { url: `http://${server.hostname}:${server.port}`, stop: () => {
    server.stop();
    engine.close();
  }, engine };
}
var init_src = __esm(() => {
  init_permissions();
  init_engine();
  init_providers();
  init_extensions();
  init_auth();
  init_doctor();
  init_tools();
});

// packages/sdk/src/index.ts
class EasyDevClient {
  baseURL;
  password;
  constructor(baseURL = "http://127.0.0.1:4096", password) {
    this.baseURL = baseURL;
    this.password = password;
  }
  async request(path, init = {}) {
    const res = await fetch(`${this.baseURL}${path}`, {
      ...init,
      headers: { "content-type": "application/json", accept: "application/json", ...this.password ? { authorization: `Bearer ${this.password}` } : {}, ...init.headers ?? {} }
    });
    if (!(res.headers.get("content-type") ?? "").includes("application/json")) {
      await res.text().catch(() => "");
      throw new Error(NOT_API_MESSAGE);
    }
    const data = await res.json().catch(() => {
      throw new Error(NOT_API_MESSAGE);
    });
    if (!res.ok)
      throw new Error(`EasyDev API ${res.status}: ${data?.error ?? JSON.stringify(data).slice(0, 300)}`);
    return data;
  }
  health() {
    return this.request("/health");
  }
  async testConnection() {
    try {
      const h = await this.health();
      if (h.ok !== true && h.healthy !== true)
        throw new Error(NOT_API_MESSAGE);
      return h;
    } catch (e) {
      if (e.message.includes("404")) {
        const h = await this.request("/global/health");
        if (h.healthy !== true)
          throw new Error(NOT_API_MESSAGE);
        return { ok: true, version: h.version };
      }
      throw e;
    }
  }
  agents() {
    return this.request("/agent");
  }
  providers() {
    return this.request("/provider");
  }
  config() {
    return this.request("/config");
  }
  sessions() {
    return this.request("/session");
  }
  createSession(body = {}) {
    return this.request("/session", { method: "POST", body: JSON.stringify(body) });
  }
  prompt(sessionID, text, opts = {}) {
    return this.request(`/session/${sessionID}/message`, { method: "POST", body: JSON.stringify({ text, ...opts }) });
  }
  messages(sessionID) {
    return this.request(`/session/${sessionID}/message`);
  }
  fork(sessionID) {
    return this.request(`/session/${sessionID}/fork`, { method: "POST", body: "{}" });
  }
  share(sessionID) {
    return this.request(`/session/${sessionID}/share`, { method: "POST", body: "{}" });
  }
  gitStatus() {
    return this.request("/git/status");
  }
  gitDiff(opts = {}) {
    const q = new URLSearchParams;
    if (opts.path)
      q.set("path", opts.path);
    if (opts.staged)
      q.set("staged", "1");
    return this.request(`/git/diff?${q}`);
  }
  gitBranches() {
    return this.request("/git/branches");
  }
  gitCommit(message, opts = {}) {
    return this.request("/git/commit", { method: "POST", body: JSON.stringify({ message, ...opts }) });
  }
  gitPush(opts = {}) {
    return this.request("/git/push", { method: "POST", body: JSON.stringify(opts) });
  }
  fileTree(path = ".", depth = 2) {
    return this.request(`/file/tree?path=${encodeURIComponent(path)}&depth=${depth}`);
  }
  fileRead(path) {
    return this.request(`/file/read?path=${encodeURIComponent(path)}`);
  }
  grep(pattern) {
    return this.request(`/find/grep?pattern=${encodeURIComponent(pattern)}`);
  }
  glob(pattern) {
    return this.request(`/find/glob?pattern=${encodeURIComponent(pattern)}`);
  }
  terminalExec(command, opts = {}) {
    return this.request("/terminal/exec?stream=0", { method: "POST", body: JSON.stringify({ command, ...opts }) });
  }
  async* events() {
    const res = await fetch(`${this.baseURL}/event`, { headers: { accept: "text/event-stream", ...this.password ? { authorization: `Bearer ${this.password}` } : {} } });
    if (!(res.headers.get("content-type") ?? "").includes("text/event-stream"))
      throw new Error(NOT_API_MESSAGE);
    const reader = res.body.getReader();
    const decoder = new TextDecoder;
    let buffer = "";
    for (;; ) {
      const { done, value } = await reader.read();
      if (done)
        break;
      buffer += decoder.decode(value, { stream: true });
      const chunks = buffer.split(`

`);
      buffer = chunks.pop() ?? "";
      for (const chunk of chunks) {
        const data = chunk.split(`
`).find((l) => l.startsWith("data: "))?.slice(6);
        if (data)
          yield JSON.parse(data);
      }
    }
  }
}
var NOT_API_MESSAGE = "This address is not an Easy Dev API (got HTML). Check the URL and port.";

// packages/tui/src/term.ts
function charWidth(ch) {
  const cp = ch.codePointAt(0);
  if (cp === 0)
    return 0;
  if (cp < 32 || cp >= 127 && cp < 160)
    return 0;
  if (cp >= 768 && cp <= 879)
    return 0;
  if (cp >= 1552 && cp <= 1562)
    return 0;
  if (cp >= 1611 && cp <= 1631)
    return 0;
  if (cp === 1648 || cp === 8204 || cp === 8205 || cp === 65279)
    return 0;
  if (cp >= 4352 && cp <= 4447 || cp >= 11904 && cp <= 42191 || cp >= 44032 && cp <= 55203 || cp >= 63744 && cp <= 64255 || cp >= 65072 && cp <= 65135 || cp >= 65280 && cp <= 65376 || cp >= 127744 && cp <= 129791 || cp >= 131072 && cp <= 262141)
    return 2;
  return 1;
}
function shapeArabic(text) {
  const chars = [...text];
  let out = "";
  for (let i = 0;i < chars.length; i++) {
    const ch = chars[i];
    if (ch === "‌")
      continue;
    if (!FORMS[ch]) {
      out += ch;
      continue;
    }
    if (ch === "ل") {
      let j = i + 1;
      while (j < chars.length && isMark(chars[j]))
        j++;
      const lig = j < chars.length ? LAM_ALEF[chars[j]] : undefined;
      if (lig) {
        let p = i - 1;
        while (p >= 0 && isMark(chars[p]))
          p--;
        const prevJoins = p >= 0 && (joinsForward(chars[p]) || chars[p] === "‍");
        out += prevJoins ? lig[1] : lig[0];
        out += chars.slice(i + 1, j).join("");
        i = j;
        continue;
      }
    }
    let p = i - 1;
    while (p >= 0 && isMark(chars[p]))
      p--;
    let n = i + 1;
    while (n < chars.length && isMark(chars[n]))
      n++;
    const prevJoins = p >= 0 && (joinsForward(chars[p]) || chars[p] === "‍") && joinsBackward(ch);
    const nextJoins = n < chars.length && joinsForward(ch) && (joinsBackward(chars[n]) || chars[n] === "‍");
    const f = FORMS[ch];
    out += prevJoins && nextJoins ? f[3] ?? f[1] : prevJoins ? f[1] : nextJoins ? f[2] ?? f[0] : f[0];
  }
  return out.replace(/\u200d/g, "");
}
function displayLine(line) {
  if (!hasRTL(line))
    return line;
  const shaped = shapeArabic(line);
  const chars = [...shaped];
  const para = (() => {
    for (const ch of chars) {
      const d = charDir(ch);
      if (d !== "N")
        return d;
    }
    return "L";
  })();
  const runs = [];
  for (const ch of chars) {
    const d = charDir(ch);
    if (runs.length && runs[runs.length - 1].dir === d)
      runs[runs.length - 1].text += ch;
    else
      runs.push({ dir: d, text: ch });
  }
  for (let i = 0;i < runs.length; i++) {
    if (runs[i].dir !== "N")
      continue;
    const before = runs[i - 1]?.dir, after = runs[i + 1]?.dir;
    runs[i].dir = before && before === after ? before : para;
  }
  const merged = [];
  for (const r of runs) {
    if (merged.length && merged[merged.length - 1].dir === r.dir)
      merged[merged.length - 1].text += r.text;
    else
      merged.push({ ...r });
  }
  const visual = (r) => r.dir === "R" ? [...r.text].reverse().join("") : r.text;
  if (para === "R")
    return merged.reverse().map(visual).join("");
  return merged.map(visual).join("");
}
function mouseEnabled(env, columns) {
  if (env.EASYDEV_MOUSE === "1")
    return true;
  if (env.EASYDEV_MOUSE === "0")
    return false;
  const termux = !!env.TERMUX_VERSION || (env.PREFIX ?? "").includes("com.termux");
  if (termux)
    return false;
  if (columns > 0 && columns < 80)
    return false;
  return true;
}

class InputTokenizer {
  opts;
  constructor(opts = {}) {
    this.opts = opts;
  }
  buf = "";
  pasting = false;
  push(chunk) {
    this.buf += chunk;
    const tokens = [];
    for (;; ) {
      if (!this.buf)
        break;
      if (this.pasting) {
        const end = this.buf.indexOf("\x1B[201~");
        if (end < 0) {
          const keep = Math.min(this.buf.length, 5);
          const text = this.buf.slice(0, this.buf.length - keep);
          if (text)
            tokens.push(text);
          this.buf = this.buf.slice(this.buf.length - keep);
          break;
        }
        if (end > 0)
          tokens.push(this.buf.slice(0, end));
        this.buf = this.buf.slice(end + 6);
        this.pasting = false;
        continue;
      }
      const s = this.buf;
      if (s[0] !== "\x1B") {
        const ch = [...s][0];
        tokens.push(ch);
        this.buf = s.slice(ch.length);
        continue;
      }
      if (s.length === 1)
        break;
      const c1 = s[1];
      if (c1 === "[") {
        const m = s.match(/^\x1b\[([<>=?]*)([0-9;]*)([@-~])/);
        if (!m) {
          if (/^\x1b\[[<>=?0-9;]*$/.test(s))
            break;
          this.buf = s.slice(2);
          continue;
        }
        const [, priv, params, final] = m;
        this.buf = s.slice(m[0].length);
        if (priv.includes("<")) {
          const btn = Number(params.split(";")[0]);
          if (this.opts.mouseWheel && final === "M" && (btn === 64 || btn === 65))
            tokens.push(m[0]);
          continue;
        }
        if (priv)
          continue;
        if (final === "~" && params === "200") {
          this.pasting = true;
          continue;
        }
        if (final === "~" && params === "201")
          continue;
        if (final === "I" || final === "O")
          continue;
        if (KNOWN_CSI.has(final) || final === "~" && KNOWN_CSI_TILDE.has(params.split(";")[0])) {
          tokens.push(m[0]);
        }
        continue;
      }
      if (c1 === "]") {
        const end = s.search(/\x07|\x1b\\/);
        if (end < 0) {
          if (s.length < 4096)
            break;
          this.buf = "";
          continue;
        }
        this.buf = s.slice(end + (s[end] === "\x07" ? 1 : 2));
        continue;
      }
      if (c1 === "O") {
        if (s.length < 3)
          break;
        const map = { A: "\x1B[A", B: "\x1B[B", C: "\x1B[C", D: "\x1B[D", H: "\x1B[H", F: "\x1B[F" };
        if (map[s[2]])
          tokens.push(map[s[2]]);
        this.buf = s.slice(3);
        continue;
      }
      const ch = [...s.slice(1)][0];
      tokens.push("\x1B" + ch);
      this.buf = s.slice(1 + ch.length);
    }
    return tokens;
  }
  flush() {
    if (this.buf === "\x1B") {
      this.buf = "";
      return ["\x1B"];
    }
    this.buf = "";
    return [];
  }
}
function colorEnabled(env, isTTY = true) {
  if (!isTTY)
    return false;
  if ("NO_COLOR" in env)
    return false;
  if (env.TERM === "dumb")
    return false;
  return true;
}
function frameWidth(columns) {
  return Math.max(40, columns || 80);
}
function statusLine(parts, width) {
  const tail = `${parts.model} · ${parts.tokens.toLocaleString()} tok · $${parts.cost.toFixed(4)}`;
  const full = `easy_dev ${parts.dir}${parts.branch ? " ⎇ " + parts.branch : ""} · ${parts.agent} · ${tail}`;
  if (textWidth(full) <= width)
    return full;
  const short = `${parts.agent} · ${tail}`;
  if (textWidth(short) <= width)
    return short;
  return tail.length <= width ? tail : tail.slice(0, Math.max(0, width - 1)) + "…";
}
function collapsedToolLine(done, title, arg, output) {
  const lines = output ? output.split(`
`).filter((l) => l.trim()).length : 0;
  const suffix = done && lines > 1 ? ` (${lines} lines, /details to expand)` : "";
  return `${done ? "✓" : "◐"} ${title} ${arg}${suffix}`.trimEnd();
}
function fuzzyMatch(query, candidate) {
  const q = query.toLowerCase(), c = candidate.toLowerCase();
  if (!q)
    return true;
  if (c.includes(q))
    return true;
  let i = 0;
  for (const ch of c)
    if (ch === q[i]) {
      i++;
      if (i === q.length)
        return true;
    }
  return false;
}
var textWidth = (s) => [...s].reduce((n, ch) => n + charWidth(ch), 0), FORMS, RIGHT_JOINING, NON_JOINING, LAM_ALEF, isMark = (ch) => {
  const cp = ch.codePointAt(0);
  return cp >= 1611 && cp <= 1631 || cp === 1648 || cp >= 1552 && cp <= 1562;
}, joinsForward = (ch) => !!FORMS[ch] && !RIGHT_JOINING.has(ch) && !NON_JOINING.has(ch), joinsBackward = (ch) => !!FORMS[ch] && !NON_JOINING.has(ch), isRTLChar = (ch) => {
  const cp = ch.codePointAt(0);
  return cp >= 1424 && cp <= 1535 || cp >= 1536 && cp <= 1791 || cp >= 1872 && cp <= 1919 || cp >= 2208 && cp <= 2303 || cp >= 64285 && cp <= 65023 || cp >= 65136 && cp <= 65279;
}, hasRTL = (s) => [...s].some(isRTLChar), charDir = (ch) => {
  if (isRTLChar(ch))
    return "R";
  if (/[A-Za-z\u00c0-\u024f]/.test(ch))
    return "L";
  if (/[0-9]/.test(ch))
    return "L";
  return "N";
}, KNOWN_CSI, KNOWN_CSI_TILDE;
var init_term = __esm(() => {
  FORMS = {
    "ء": ["ﺀ", "ﺀ"],
    "آ": ["ﺁ", "ﺂ"],
    "أ": ["ﺃ", "ﺄ"],
    "ؤ": ["ﺅ", "ﺆ"],
    "إ": ["ﺇ", "ﺈ"],
    "ئ": ["ﺉ", "ﺊ", "ﺋ", "ﺌ"],
    "ا": ["ﺍ", "ﺎ"],
    "ب": ["ﺏ", "ﺐ", "ﺑ", "ﺒ"],
    "ة": ["ﺓ", "ﺔ"],
    "ت": ["ﺕ", "ﺖ", "ﺗ", "ﺘ"],
    "ث": ["ﺙ", "ﺚ", "ﺛ", "ﺜ"],
    "ج": ["ﺝ", "ﺞ", "ﺟ", "ﺠ"],
    "ح": ["ﺡ", "ﺢ", "ﺣ", "ﺤ"],
    "خ": ["ﺥ", "ﺦ", "ﺧ", "ﺨ"],
    "د": ["ﺩ", "ﺪ"],
    "ذ": ["ﺫ", "ﺬ"],
    "ر": ["ﺭ", "ﺮ"],
    "ز": ["ﺯ", "ﺰ"],
    "س": ["ﺱ", "ﺲ", "ﺳ", "ﺴ"],
    "ش": ["ﺵ", "ﺶ", "ﺷ", "ﺸ"],
    "ص": ["ﺹ", "ﺺ", "ﺻ", "ﺼ"],
    "ض": ["ﺽ", "ﺾ", "ﺿ", "ﻀ"],
    "ط": ["ﻁ", "ﻂ", "ﻃ", "ﻄ"],
    "ظ": ["ﻅ", "ﻆ", "ﻇ", "ﻈ"],
    "ع": ["ﻉ", "ﻊ", "ﻋ", "ﻌ"],
    "غ": ["ﻍ", "ﻎ", "ﻏ", "ﻐ"],
    "ف": ["ﻑ", "ﻒ", "ﻓ", "ﻔ"],
    "ق": ["ﻕ", "ﻖ", "ﻗ", "ﻘ"],
    "ك": ["ﻙ", "ﻚ", "ﻛ", "ﻜ"],
    "ل": ["ﻝ", "ﻞ", "ﻟ", "ﻠ"],
    "م": ["ﻡ", "ﻢ", "ﻣ", "ﻤ"],
    "ن": ["ﻥ", "ﻦ", "ﻧ", "ﻨ"],
    "ه": ["ﻩ", "ﻪ", "ﻫ", "ﻬ"],
    "و": ["ﻭ", "ﻮ"],
    "ى": ["ﻯ", "ﻰ"],
    "ي": ["ﻱ", "ﻲ", "ﻳ", "ﻴ"],
    "پ": ["ﭖ", "ﭗ", "ﭘ", "ﭙ"],
    "چ": ["ﭺ", "ﭻ", "ﭼ", "ﭽ"],
    "ژ": ["ﮊ", "ﮋ"],
    "ک": ["ﮎ", "ﮏ", "ﮐ", "ﮑ"],
    "گ": ["ﮒ", "ﮓ", "ﮔ", "ﮕ"],
    "ی": ["ﯼ", "ﯽ", "ﯾ", "ﯿ"],
    "ے": ["ﮮ", "ﮯ"],
    "ھ": ["ﮪ", "ﮫ", "ﮬ", "ﮭ"],
    "ٹ": ["ﭦ", "ﭧ", "ﭨ", "ﭩ"],
    "ڈ": ["ﮈ", "ﮉ"],
    "ڑ": ["ﮌ", "ﮍ"],
    "ں": ["ﮞ", "ﮟ"]
  };
  RIGHT_JOINING = new Set([..."اآأإدذرزژوؤةىےڈڑ"]);
  NON_JOINING = new Set([..."ء"]);
  LAM_ALEF = {
    "آ": ["ﻵ", "ﻶ"],
    "أ": ["ﻷ", "ﻸ"],
    "إ": ["ﻹ", "ﻺ"],
    "ا": ["ﻻ", "ﻼ"]
  };
  KNOWN_CSI = new Set(["A", "B", "C", "D", "H", "F", "Z"]);
  KNOWN_CSI_TILDE = new Set(["1", "2", "3", "4", "5", "6", "7", "8", "11", "13", "15", "17", "19", "20", "21", "23", "24"]);
});

// packages/tui/src/index.ts
import { readFileSync as readFileSync13, existsSync as existsSync17 } from "node:fs";
import { join as join21, basename } from "node:path";
import { spawn } from "node:child_process";
function pad(s, w) {
  const d = w - visWidth(s);
  return d > 0 ? s + " ".repeat(d) : s;
}
function trunc(s, w) {
  if (visWidth(s) <= w)
    return s;
  let out = "", n = 0;
  for (const ch of strip(s)) {
    const cw = textWidth(ch);
    if (n + cw > w - 1)
      break;
    out += ch;
    n += cw;
  }
  return out + "…";
}
function wrapText(text, width) {
  const lines = [];
  for (const para of text.split(`
`)) {
    if (!para) {
      lines.push("");
      continue;
    }
    let cur = "";
    for (const word of para.split(/(?<=\s)/)) {
      if (visWidth(cur) + visWidth(word) > width && cur.trim()) {
        lines.push(cur.replace(/\s+$/, ""));
        cur = word.replace(/^\s+/, "");
      } else
        cur += word;
      while (visWidth(cur) > width) {
        let n = 0, i = 0;
        for (const ch of cur) {
          const cw = textWidth(ch);
          if (n + cw > width)
            break;
          n += cw;
          i += ch.length;
        }
        lines.push(cur.slice(0, i));
        cur = cur.slice(i);
      }
    }
    lines.push(cur.replace(/\s+$/, ""));
  }
  return lines;
}
function fuzzyFiles(files, query) {
  return files.filter((f) => fuzzyMatch(query, f)).slice(0, 10);
}
function diffLine(line) {
  if (/^\+(?!\+\+)/.test(line))
    return GREEN + line + R;
  if (/^-(?!--)/.test(line))
    return RED + line + R;
  if (line.startsWith("@@"))
    return CYAN + line + R;
  if (/^(diff |index |---|\+\+\+)/.test(line))
    return DIM + line + R;
  return line;
}
async function runTui(directory, opts = {}) {
  const engine = new Engine2(directory);
  await engine.init();
  let agentName = opts.agent ?? "build";
  let modelRef = opts.model;
  let themeName = engine.config.theme ?? "dark";
  let details = false, thinking = false;
  let session = opts.sessionID ? engine.store.getSession(opts.sessionID) : undefined;
  if (!session)
    session = engine.store.createSession(directory, agentName, opts.model);
  const theme = () => COLOR ? THEMES[themeName] ?? THEMES.dark : { accent: "", muted: "", bg: "" };
  const accent = () => theme().accent, muted = () => theme().muted;
  const primaries = engine.agents.filter((a) => a.mode !== "subagent").map((a) => a.name);
  const customCmds = () => loadCommands(directory, engine.config);
  const allSlash = () => [...SLASH_COMMANDS, ...customCmds().map((c) => "/" + c.name)];
  const blocks = [];
  for (const m of engine.store.messages(session.id)) {
    if (m.role === "user")
      blocks.push({ kind: "user", text: m.content });
    else if (m.role === "assistant" && m.content)
      blocks.push({ kind: "assistant", text: m.content });
    else if (m.role === "tool")
      blocks.push({ kind: "tool", text: "", title: m.toolCalls?.name ?? "tool", output: m.content, done: true });
  }
  let todos = engine.store.getTodos(session.id) ?? [];
  let input = "", cursor = 0, busy = false, spinner = 0, scrollBack = 0;
  let menuIdx = 0, history = [], histIdx = -1;
  let picker = null;
  let modal = null;
  let abort = null;
  let quit = false, lastCtrlC = 0;
  const files = () => {
    try {
      return walk(directory);
    } catch {
      return [];
    }
  };
  const modelLabel = () => modelRef ?? engine.store.getSession(session.id)?.model ?? engine.config.model ?? "easydev/easydev-free-code";
  const agentLabel = () => agentName.charAt(0).toUpperCase() + agentName.slice(1);
  function mdLines(text, width) {
    const out = [];
    let inCode = false;
    for (const raw of text.split(`
`)) {
      if (raw.trim().startsWith("```")) {
        inCode = !inCode;
        out.push(muted() + "  " + raw.trim() + R);
        continue;
      }
      if (inCode) {
        for (const l of wrapText(raw, width - 2))
          out.push(YEL + "  " + l + R);
        continue;
      }
      if (/^#{1,6} /.test(raw)) {
        out.push(accent() + B + displayLine(raw.replace(/^#+\s*/, "")) + R);
        continue;
      }
      if (/^\s*[-*] /.test(raw)) {
        const body = raw.replace(/^\s*[-*] /, "");
        wrapText(body, width - 4).forEach((l, i) => out.push((i === 0 ? accent() + "  • " + R : "    ") + inline(displayLine(l))));
        continue;
      }
      for (const l of wrapText(raw, width))
        out.push(inline(displayLine(l)));
    }
    return out;
  }
  const inline = (s) => s.replace(/\*\*([^*]+)\*\*/g, B + WHITE + "$1" + R).replace(/`([^`]+)`/g, YEL + "$1" + R);
  function blockLines(b, width) {
    if (b.kind === "user") {
      const inner = width - 4;
      const lines = wrapText(b.text, inner);
      return [
        muted() + "╭" + "─".repeat(width - 2) + "╮" + R,
        ...lines.map((l) => muted() + "│ " + R + WHITE + pad(displayLine(l), inner) + muted() + " │" + R),
        muted() + "╰" + "─".repeat(width - 2) + "╯" + R,
        ""
      ];
    }
    if (b.kind === "tool") {
      if (!details)
        return [muted() + displayLine(trunc(collapsedToolLine(Boolean(b.done), b.title ?? "tool", b.text, b.output), width)) + R, ""];
      const head = `${b.done ? GREEN + "✓" : YEL + "◐"}${R} ${B}${b.title ?? "tool"}${R} ${muted()}${displayLine(trunc(b.text, width - 14))}${R}`;
      const lines = [head];
      if (details && b.output) {
        const outLines = b.output.split(`
`).slice(0, 14);
        for (const l of outLines)
          for (const w of wrapText(l, width - 4))
            lines.push(muted() + "│ " + R + diffLine(/^[+\-@]/.test(w) ? w : displayLine(w)));
        if (b.output.split(`
`).length > 14)
          lines.push(muted() + `│ … ${b.output.split(`
`).length - 14} more lines` + R);
      }
      lines.push("");
      return lines;
    }
    if (b.kind === "error")
      return [...wrapText(b.text, width - 2).map((l) => RED + "✗ " + displayLine(l) + R), ""];
    if (b.kind === "system")
      return [...wrapText(b.text, width - 2).map((l) => muted() + displayLine(l) + R), ""];
    return [...mdLines(b.text, width), ""];
  }
  function sidebarLines(h) {
    const s = engine.store.getSession(session.id);
    const lsp = engine.lsp.status().filter((l) => l.running).map((l) => l.name).join(", ") || "off";
    const lines = [
      B + WHITE + displayLine(trunc(s.title || "New session", 26)) + R,
      "",
      muted() + "Agent" + R,
      `  ${accent()}●${R} ${agentLabel()}`,
      muted() + "Model" + R,
      "  " + trunc(modelLabel(), 26),
      muted() + "Context" + R,
      `  ${(s.inputTokens + s.outputTokens).toLocaleString()} tok · $${s.cost.toFixed(4)}`,
      muted() + "LSP" + R,
      "  " + trunc(lsp, 26),
      "",
      B + "Sessions" + R
    ];
    for (const x of engine.store.listSessions(directory).slice(0, 8))
      lines.push((x.id === session.id ? accent() + "▸ " : muted() + "  ") + displayLine(trunc(x.title || x.id, 24)) + R);
    if (todos.length) {
      lines.push("", B + "Todos" + R);
      for (const t of todos.slice(0, 8))
        lines.push(`  ${t.status === "completed" ? GREEN + "✓" : t.status === "in_progress" ? YEL + "◐" : muted() + "○"}${R} ${displayLine(trunc(t.content, 22))}`);
    }
    lines.push("", muted() + trunc(directory, 26) + R);
    return lines.slice(0, h);
  }
  function menuItems() {
    if (input.startsWith("/") && !input.includes(" ") && !input.includes(`
`)) {
      const q = input.toLowerCase();
      const items = allSlash().filter((c) => c.startsWith(q)).map((c) => ({ label: c, hint: SLASH_DESC[c] ?? customCmds().find((x) => "/" + x.name === c)?.description ?? "", value: c }));
      return items.length ? { items, kind: "slash" } : null;
    }
    const m = input.slice(0, cursor).match(/@([\w./-]*)$/);
    if (m) {
      const agents = engine.agents.filter((a) => fuzzyMatch(m[1], a.name)).map((a) => ({ label: "@" + a.name, hint: `agent — ${a.description}`, value: a.name }));
      const items = [...agents, ...fuzzyFiles(files(), m[1]).map((f) => ({ label: "@" + f, hint: "file", value: f }))].slice(0, 10);
      return items.length ? { items, kind: "file" } : null;
    }
    return null;
  }
  function frame() {
    const W = frameWidth(process.stdout.columns);
    const H = Math.max(12, process.stdout.rows || 24);
    const sideW = W >= 104 ? 30 : 0;
    const mainW = W - sideW - (sideW ? 3 : 2);
    const inputLines = wrapText(input || "", mainW - 4);
    const boxH = Math.min(6, Math.max(3, inputLines.length + 2));
    const menu = picker ? null : menuItems();
    const menuH = menu ? Math.min(8, menu.items.length) + 2 : 0;
    const bodyH = H - boxH - menuH - 2;
    const lines = [];
    let body = [];
    if (!blocks.length && !busy) {
      const logo = mainW >= 68 ? LOGO : LOGO_SMALL;
      const top = Math.max(0, Math.floor((bodyH - logo.length - 6) / 2));
      body = Array(top).fill("");
      for (const l of logo)
        body.push(accent() + B + " ".repeat(Math.max(0, Math.floor((mainW - visWidth(l)) / 2))) + l + R);
      body.push("", muted() + " ".repeat(Math.max(0, Math.floor((mainW - 44) / 2))) + "Ask anything…  / commands · @ files · ! shell" + R);
      body.push(muted() + " ".repeat(Math.max(0, Math.floor((mainW - 38) / 2))) + "tab agent · ctrl+p palette · ctrl+n new" + R);
    } else {
      for (const b of blocks)
        body.push(...blockLines(b, mainW));
      if (busy)
        body.push(`${accent()}${"⠋⠙⠹⠸⠼⠴⠦⠧⠇⠏"[spinner % 10]}${R} ${muted()}${agentLabel()} is working… esc to interrupt${R}`);
    }
    const maxScroll = Math.max(0, body.length - bodyH);
    scrollBack = Math.min(scrollBack, maxScroll);
    const view = body.slice(body.length - bodyH - scrollBack, body.length - scrollBack || undefined);
    while (view.length < bodyH) {
      if (!blocks.length && !busy)
        view.push("");
      else
        view.unshift("");
    }
    const side = sideW ? sidebarLines(bodyH) : [];
    for (let i = 0;i < bodyH; i++) {
      let line = " " + pad(view[i] ?? "", mainW);
      if (sideW)
        line += muted() + " │ " + R + pad(side[i] ?? "", sideW - 2);
      lines.push(pad(line, W));
    }
    if (menu) {
      const shown = menu.items.slice(0, 8);
      menuIdx = Math.min(menuIdx, shown.length - 1);
      lines.push(" " + muted() + "╭" + "─".repeat(mainW - 2) + "╮" + R);
      shown.forEach((it, i) => {
        const sel = i === menuIdx;
        lines.push(" " + muted() + "│" + R + (sel ? accent() + B + " ▸ " : "   ") + pad(displayLine(trunc(it.label, 22)), 22) + muted() + displayLine(trunc(it.hint ?? "", mainW - 30)) + R + " ".repeat(Math.max(0, mainW - 2 - 3 - 22 - visWidth(trunc(it.hint ?? "", mainW - 30)))) + muted() + "│" + R);
      });
      for (let i = shown.length;i < Math.min(8, menu.items.length); i++)
        lines.push("");
      lines.push(" " + muted() + "╰" + "─".repeat(mainW - 2) + "╯" + R);
    }
    const border = busy ? muted() : accent();
    lines.push(" " + border + "╭" + "─".repeat(mainW - 2) + "╮" + R);
    const shownInput = inputLines.slice(-(boxH - 2));
    for (let i = 0;i < boxH - 2; i++) {
      let content;
      if (!input && i === 0)
        content = muted() + `Ask ${agentLabel()}…  ( / commands · @ files )` + R;
      else
        content = WHITE + displayLine(shownInput[i] ?? "") + R;
      lines.push(" " + border + "│ " + R + pad(content, mainW - 4) + border + " │" + R);
    }
    lines.push(" " + border + "╰─ " + R + `${accent()}${B}${agentLabel()}${R} ${muted()}·${R} ${trunc(modelLabel(), mainW - 24)} ` + border + "─".repeat(Math.max(0, mainW - 8 - visWidth(agentLabel()) - visWidth(trunc(modelLabel(), mainW - 24)))) + "╯" + R);
    const s = engine.store.getSession(session.id);
    const branch = (() => {
      try {
        return readFileSync13(join21(directory, ".git/HEAD"), "utf8").trim().replace("ref: refs/heads/", "");
      } catch {
        return "";
      }
    })();
    lines.push(pad(" " + muted() + statusLine({
      dir: basename(directory),
      branch,
      agent: agentLabel(),
      model: modelLabel(),
      tokens: s.inputTokens + s.outputTokens,
      cost: s.cost
    }, W - 1) + R, W));
    if (picker || modal) {
      const items = picker ? picker.items.filter((i) => i.label.toLowerCase().includes(picker.query.toLowerCase())) : [];
      const rows = modal ? modal.options.map((o, i) => `${i + 1}. ${o}`) : items.slice(0, 10).map((i) => i.label + (i.hint ? "  " + i.hint : ""));
      const title = modal ? modal.title : picker.title + (picker.query ? `  /${picker.query}` : "");
      const bodyLines = modal ? modal.body.split(`
`).slice(0, Math.max(1, H - rows.length - 6)) : [];
      const ow = Math.min(W - 4, Math.max(44, ...rows.map((r) => visWidth(r) + 6), visWidth(title) + 6, ...bodyLines.map((r) => Math.min(visWidth(r), W - 10) + 4)));
      const oh = rows.length + bodyLines.length + (modal ? 3 : 3);
      const x = Math.floor((W - ow) / 2), y = Math.max(1, Math.floor((H - oh) / 2));
      const overlay = [
        accent() + "╭" + "─".repeat(ow - 2) + "╮" + R,
        accent() + "│ " + R + B + pad(displayLine(trunc(title, ow - 4)), ow - 4) + accent() + " │" + R
      ];
      for (const bl of bodyLines)
        overlay.push(accent() + "│ " + R + pad(diffLine(trunc(bl, ow - 4)), ow - 4) + accent() + " │" + R);
      rows.forEach((r, i) => {
        const sel = picker ? i === picker.idx : false;
        overlay.push(accent() + "│" + R + (sel ? accent() + B + " ▸ " : "   ") + pad(displayLine(trunc(r, ow - 6)), ow - 6) + accent() + "│" + R);
      });
      overlay.push(accent() + "╰" + "─".repeat(ow - 2) + "╯" + R);
      overlay.forEach((l, i) => {
        if (lines[y + i] !== undefined)
          lines[y + i] = " ".repeat(x) + l;
      });
    }
    return lines.slice(0, H).join(`\r
`);
  }
  let renderQueued = false;
  function render() {
    if (!process.stdout.isTTY)
      return;
    if (renderQueued)
      return;
    renderQueued = true;
    setTimeout(() => {
      renderQueued = false;
      process.stdout.write("\x1B[H" + frame() + "\x1B[J");
      const H = Math.max(12, process.stdout.rows || 24);
      const W = frameWidth(process.stdout.columns);
      const sideW = W >= 104 ? 30 : 0, mainW = W - sideW - (sideW ? 3 : 2);
      const before = input.slice(0, cursor);
      const bl = wrapText(before, mainW - 4);
      const row = H - 1 - Math.min(6, Math.max(3, wrapText(input, mainW - 4).length + 2)) + 1 + Math.min(bl.length - 1, 3);
      const curLine = wrapText(input, mainW - 4)[Math.min(bl.length - 1, 3)] ?? "";
      const beforeW = visWidth(bl[bl.length - 1] ?? "");
      const col = hasRTL(curLine) ? 3 + Math.max(0, visWidth(curLine) - beforeW) : 3 + beforeW;
      process.stdout.write(`\x1B[${Math.max(1, row)};${col}H`);
    }, 16);
  }
  function sys(text) {
    blocks.push({ kind: "system", text });
    scrollBack = 0;
    render();
  }
  function openPicker(title, items, onPick) {
    picker = { title, items, query: "", idx: 0, onPick };
    render();
  }
  function pickModel() {
    const items = loadProviders().flatMap((p) => p.models.map((m) => ({
      label: `${p.id}/${m.id}`,
      hint: p.name,
      value: `${p.id}/${m.id}`
    })));
    openPicker("Select model", items, (v) => {
      modelRef = v;
      engine.store.updateSession(session.id, { model: v });
      sys(`model → ${v}`);
    });
  }
  function pickAgent() {
    openPicker("Select agent", engine.agents.map((a) => ({ label: a.name, hint: a.description, value: a.name })), (v) => {
      agentName = v;
      sys(`agent → ${v}`);
    });
  }
  function pickSession() {
    openPicker("Resume session", engine.store.listSessions(directory).map((s) => ({
      label: s.title || s.id,
      hint: `${s.model ?? "easydev/easydev-free-code"} · ${s.inputTokens + s.outputTokens} tok`,
      value: s.id
    })), (v) => {
      const s = engine.store.getSession(v);
      if (!s)
        return;
      session = s;
      agentName = s.agent;
      modelRef = s.model;
      blocks.length = 0;
      for (const m of engine.store.messages(s.id)) {
        if (m.role === "user")
          blocks.push({ kind: "user", text: m.content });
        else if (m.role === "assistant" && m.content)
          blocks.push({ kind: "assistant", text: m.content });
        else if (m.role === "tool")
          blocks.push({ kind: "tool", text: "", title: m.toolCalls?.name ?? "tool", output: m.content, done: true });
      }
      todos = engine.store.getTodos(s.id) ?? [];
      sys(`resumed ${s.title || s.id}`);
      render();
    });
  }
  function palette() {
    openPicker("Commands", allSlash().map((c) => ({ label: c, hint: SLASH_DESC[c] ?? "", value: c })), (v) => {
      handleLine(v);
    });
  }
  async function send(text, agent, model) {
    if (!agent) {
      const mention = text.match(/(?:^|\s)@([\w-]+)/);
      const target = mention && engine.agents.find((a) => a.name === mention[1]);
      if (target) {
        agent = target.name;
        text = text.replace(`@${target.name}`, "").trim() || text;
      }
    }
    let prompt = text;
    for (const match of text.matchAll(/@([\w./-]+)/g)) {
      const path = join21(directory, match[1]);
      if (existsSync17(path))
        prompt += `
<file path="${match[1]}">
${readFileSync13(path, "utf8").slice(0, 20000)}
</file>`;
    }
    blocks.push({ kind: "user", text });
    const reply = { kind: "assistant", text: "" };
    blocks.push(reply);
    busy = true;
    scrollBack = 0;
    abort = new AbortController;
    render();
    const spin = setInterval(() => {
      spinner++;
      render();
    }, 90);
    try {
      const result = await engine.prompt(session.id, prompt, {
        agent: agent ?? agentName,
        model: model ?? modelRef,
        signal: abort.signal,
        ask: (tool, target, detail) => new Promise((resolve) => modal = {
          title: `Allow ${tool}?`,
          body: detail ?? `${tool}  ${target}`,
          options: ["Allow once (y)", "Always allow (a)", "Reject (n)"],
          resolve: (v) => resolve(v.startsWith("Always") ? "always" : v.startsWith("Allow") ? "once" : "reject")
        }),
        askQuestion: (q, options) => new Promise((resolve) => modal = { title: "Question", body: q, options, resolve }),
        onEvent: (e) => {
          if (e.type === "message.token") {
            reply.text += String(e.data.token);
            render();
          }
          if (e.type === "tool.called") {
            const c = e.data;
            const arg = String(c.args.filePath ?? c.args.command ?? c.args.pattern ?? c.args.path ?? JSON.stringify(c.args).slice(0, 80));
            blocks.splice(blocks.indexOf(reply), 0, { kind: "tool", text: arg, title: c.name, done: false });
            render();
          }
          if (e.type === "tool.result") {
            const d = e.data;
            const t = [...blocks].reverse().find((b) => b.kind === "tool" && !b.done && b.title === d.name);
            if (t) {
              t.output = d.output;
              t.done = true;
            }
            render();
          }
          if (e.type === "todo.updated") {
            todos = e.data;
            render();
          }
        }
      });
      if (!reply.text)
        reply.text = result.content || "(no text reply)";
    } catch (e) {
      if (!reply.text)
        blocks.splice(blocks.indexOf(reply), 1);
      blocks.push({ kind: "error", text: abort?.signal.aborted ? "Interrupted" : e.message });
    } finally {
      clearInterval(spin);
      busy = false;
      abort = null;
      modal = null;
      render();
    }
  }
  async function handleLine(raw) {
    const line = raw.trim();
    if (!line)
      return;
    history.unshift(line);
    histIdx = -1;
    try {
      if (line === "/exit" || line === "/quit") {
        quit = true;
        return;
      }
      if (line === "/help")
        sys(allSlash().map((c) => `${c} — ${SLASH_DESC[c] ?? ""}`).join(`
`) + `
tab switch agent · ctrl+p palette · ctrl+n new · ctrl+o tool details · @file/@agent · !shell · alt+enter newline · pgup/pgdn scroll · esc interrupt`);
      else if (line === "/models")
        pickModel();
      else if (line === "/agents")
        pickAgent();
      else if (line === "/sessions" || line === "/resume")
        pickSession();
      else if (line === "/clear") {
        session = engine.store.createSession(directory, agentName, modelRef);
        blocks.length = 0;
        todos = [];
        render();
      } else if (line === "/status") {
        const s = engine.store.getSession(session.id);
        sys(`model ${modelLabel()} · agent ${agentLabel()} · ${s.inputTokens + s.outputTokens} tok · $${s.cost.toFixed(4)}
session ${s.id} — ${s.title}
directory ${directory}`);
      } else if (line === "/cost") {
        const st = engine.store.stats();
        sys(`${st.sessions} sessions · ${st.messages} messages · ${st.inputTokens + st.outputTokens} tokens (${st.inputTokens} in / ${st.outputTokens} out) · $${st.cost.toFixed(4)}`);
      } else if (line === "/diff")
        sys(await engine.snapshots.diff() || "(no changes)");
      else if (line === "/doctor") {
        await Promise.resolve().then(() => init_doctor());
        sys(formatDoctorReport2(await collectDoctorReport2(directory)));
      } else if (line === "/tools") {
        await Promise.resolve().then(() => init_tools());
        sys(builtinTools().map((t) => `${t.name} — ${t.description}`).join(`
`));
      } else if (line === "/skills") {
        await Promise.resolve().then(() => init_extensions());
        const sk = discoverSkills(directory);
        sys(sk.length ? sk.map((s) => `${s.name} — ${s.description}`).join(`
`) : "No skills discovered (.easydev/skill, .claude/skills, .agents/skills).");
      } else if (line === "/mcp") {
        const mcp = Object.entries(engine.config.mcp ?? {});
        sys(mcp.length ? mcp.map(([n, c]) => `${n} ${c.type} ${c.enabled === false ? "disabled" : "enabled"}`).join(`
`) : "No MCP servers configured. Add with `easydev mcp add <name> <command...>`");
      } else if (line === "/permissions") {
        await Promise.resolve().then(() => init_doctor());
        const { agent, rules } = effectivePermissions2(directory, agentName, engine.config);
        sys(`permissions for ${agent}:
` + Object.entries(rules).map(([t, r]) => `${t} ${typeof r === "string" ? r : JSON.stringify(r)}`).join(`
`));
      } else if (line === "/config") {
        await Promise.resolve().then(() => init_doctor());
        sys(JSON.stringify(redactConfig2(engine.config), null, 2));
      } else if (line === "/commands")
        sys(allSlash().map((c) => `${c} — ${SLASH_DESC[c] ?? ""}`).join(`
`));
      else if (line === "/themes") {
        const n = Object.keys(THEMES);
        themeName = n[(n.indexOf(themeName) + 1) % n.length];
        sys(`theme → ${themeName}`);
      } else if (line === "/details") {
        details = !details;
        sys(`tool details ${details ? "on" : "off"}`);
      } else if (line === "/thinking") {
        thinking = !thinking;
        sys(`thinking ${thinking ? "on" : "off"}`);
      } else if (line === "/new") {
        session = engine.store.createSession(directory, agentName, modelRef);
        blocks.length = 0;
        todos = [];
        render();
      } else if (line === "/undo")
        sys(await engine.snapshots.undo() ? "undone" : "nothing to undo");
      else if (line === "/redo")
        sys(await engine.snapshots.redo() ? "redone" : "nothing to redo");
      else if (line === "/compact")
        sys(`compacted → ${await engine.compact(session.id, modelRef)}`);
      else if (line === "/share")
        sys(`share link: /share/${engine.store.share(session.id)}`);
      else if (line === "/unshare") {
        engine.store.unshare(session.id);
        sys("unshared");
      } else if (line === "/export")
        sys(engine.store.exportSession(session.id, "markdown"));
      else if (line === "/init") {
        await Promise.resolve().then(() => init_snapshot());
        sys(await initAgentsFile(directory));
      } else if (line === "/connect")
        sys("Free models: `easydev auth login easydev` with a personal edz_ key from the website settings. Other providers: `easydev auth login <provider>` or set its API key env var.");
      else if (line === "/editor") {
        const tmp = join21(directory, ".easydev-prompt.txt");
        await new Promise((res) => {
          cleanup();
          const p = spawn(process.env.EDITOR ?? "vi", [tmp], { stdio: "inherit" });
          p.on("exit", () => {
            setup();
            res();
          });
        });
        const text = existsSync17(tmp) ? readFileSync13(tmp, "utf8").trim() : "";
        if (text)
          await send(text);
      } else if (line.startsWith("!")) {
        blocks.push({ kind: "user", text: line });
        const out = await new Promise((res) => {
          const p = process.platform === "win32" ? spawn("cmd", ["/c", line.slice(1)], { cwd: directory }) : spawn("bash", ["-lc", line.slice(1)], { cwd: directory });
          let buf = "";
          p.stdout.on("data", (d) => buf += d);
          p.stderr.on("data", (d) => buf += d);
          p.on("close", () => res(buf));
          p.on("error", (e) => res(String(e)));
        });
        blocks.push({ kind: "tool", text: line.slice(1), title: "bash", output: out.slice(0, 4000), done: true });
        render();
      } else if (line.startsWith("/")) {
        const [name, ...rest] = line.slice(1).split(/\s+/);
        const cmd = customCmds().find((c) => c.name === name);
        if (cmd)
          await send(await expandCommand(cmd, rest.join(" "), directory), cmd.agent, cmd.model);
        else
          sys(`Unknown command /${name}. Try /help`);
      } else
        await send(line);
    } catch (e) {
      blocks.push({ kind: "error", text: e.message });
      render();
    }
  }
  const stdin = process.stdin, stdout = process.stdout;
  const useMouse = mouseEnabled(process.env, stdout.columns || 80);
  function setup() {
    stdout.write("\x1B[?1049h" + (useMouse ? "\x1B[?1000h\x1B[?1006h" : "\x1B[?1000l\x1B[?1006l") + "\x1B[2J");
    if (stdin.isTTY)
      stdin.setRawMode(true);
    stdin.resume();
    render();
  }
  function cleanup() {
    stdout.write("\x1B[?1000l\x1B[?1006l\x1B[?1049l");
    if (stdin.isTTY)
      stdin.setRawMode(false);
  }
  if (!stdin.isTTY || !stdout.isTTY) {
    stdout.write(LOGO.join(`
`) + `
  easy_dev · ${agentLabel()} · ${modelLabel()}
`);
    let buf = "";
    for await (const chunk of stdin) {
      buf += chunk.toString();
      let i;
      while ((i = buf.indexOf(`
`)) >= 0) {
        const line = buf.slice(0, i);
        buf = buf.slice(i + 1);
        if (line.trim())
          await handleLine(line);
        if (quit)
          break;
      }
      if (quit)
        break;
    }
    for (const b of blocks)
      if (b.kind === "assistant" || b.kind === "system")
        stdout.write(b.text + `
`);
    engine.close();
    return;
  }
  setup();
  stdout.on("resize", render);
  await new Promise((done) => {
    const finish = () => {
      cleanup();
      engine.close();
      done();
    };
    const tokenizer = new InputTokenizer({ mouseWheel: useMouse });
    let escTimer = null;
    stdin.on("data", (data) => {
      const tokens = tokenizer.push(data.toString("utf8"));
      for (const tok of tokens) {
        if (quit)
          break;
        onKey(tok);
      }
      if (escTimer)
        clearTimeout(escTimer);
      escTimer = setTimeout(() => {
        for (const tok of tokenizer.flush())
          onKey(tok);
      }, 40);
    });
    function onKey(s) {
      const mouse = s.match(/^\x1b\[<(64|65);\d+;\d+M$/);
      if (mouse) {
        scrollBack = Math.max(0, scrollBack + (mouse[1] === "64" ? 3 : -3));
        render();
        return;
      }
      if (/^\x1b\[</.test(s) || /^\x1b\[[IO]$/.test(s))
        return;
      if (modal) {
        const k = s.toLowerCase();
        const idx = k === "y" ? 0 : k === "a" ? 1 : k === "n" || s === "\x1B" ? modal.options.length - 1 : /^[1-9]$/.test(k) ? Number(k) - 1 : -1;
        if (idx >= 0 && modal.options[idx]) {
          const m = modal;
          modal = null;
          if (s === "\x1B")
            abort?.abort();
          m.resolve(m.options[idx]);
          render();
        }
        return;
      }
      if (picker) {
        const items = picker.items.filter((i) => i.label.toLowerCase().includes(picker.query.toLowerCase()));
        if (s === "\x1B" || s === "\x03") {
          picker = null;
        } else if (s === "\x1B[A")
          picker.idx = Math.max(0, picker.idx - 1);
        else if (s === "\x1B[B")
          picker.idx = Math.min(items.length - 1, picker.idx + 1);
        else if (s === "\r" || s === `
`) {
          const p = picker;
          picker = null;
          if (items[p.idx])
            p.onPick(items[p.idx].value);
        } else if (s === "") {
          picker.query = picker.query.slice(0, -1);
          picker.idx = 0;
        } else if (/^[\x20-\x7e]$/.test(s)) {
          picker.query += s;
          picker.idx = 0;
        }
        render();
        return;
      }
      const menu = menuItems();
      switch (s) {
        case "\x03":
          if (busy) {
            abort?.abort();
          } else if (Date.now() - lastCtrlC < 1500 || !input) {
            quit = true;
            finish();
            return;
          } else {
            input = "";
            cursor = 0;
            lastCtrlC = Date.now();
          }
          break;
        case "\x04":
          quit = true;
          finish();
          return;
        case "\x1B":
          if (busy)
            abort?.abort();
          else {
            input = "";
            cursor = 0;
          }
          break;
        case "\t": {
          if (menu) {
            const it = menu.items[menuIdx];
            if (menu.kind === "slash") {
              input = it.value + " ";
              cursor = input.length;
            } else {
              input = input.slice(0, cursor).replace(/@[\w./-]*$/, "@" + it.value + " ") + input.slice(cursor);
              cursor = input.length;
            }
            menuIdx = 0;
          } else {
            agentName = primaries[(primaries.indexOf(agentName) + 1) % primaries.length];
          }
          break;
        }
        case "\x10":
          palette();
          break;
        case "\x0F":
          details = !details;
          break;
        case "\x0E":
          handleLine("/new");
          break;
        case "\f":
          scrollBack = 0;
          break;
        case "\x01":
          cursor = 0;
          break;
        case "\x05":
          cursor = input.length;
          break;
        case "\x15":
          input = input.slice(cursor);
          cursor = 0;
          break;
        case "\v":
          input = input.slice(0, cursor);
          break;
        case "\x17": {
          const b = input.slice(0, cursor).replace(/\S+\s*$/, "");
          input = b + input.slice(cursor);
          cursor = b.length;
          break;
        }
        case "\x1B[A":
          if (menu)
            menuIdx = Math.max(0, menuIdx - 1);
          else if (history.length) {
            histIdx = Math.min(history.length - 1, histIdx + 1);
            input = history[histIdx];
            cursor = input.length;
          }
          break;
        case "\x1B[B":
          if (menu)
            menuIdx = Math.min(menu.items.length - 1, menuIdx + 1);
          else if (histIdx > 0) {
            histIdx--;
            input = history[histIdx];
            cursor = input.length;
          } else {
            histIdx = -1;
            input = "";
            cursor = 0;
          }
          break;
        case "\x1B[C":
          cursor = Math.min(input.length, cursor + 1);
          break;
        case "\x1B[D":
          cursor = Math.max(0, cursor - 1);
          break;
        case "\x1B[H":
        case "\x1B[1~":
          cursor = 0;
          break;
        case "\x1B[F":
        case "\x1B[4~":
          cursor = input.length;
          break;
        case "\x1B[5~":
          scrollBack += 10;
          break;
        case "\x1B[6~":
          scrollBack = Math.max(0, scrollBack - 10);
          break;
        case "\x1B[3~":
          input = input.slice(0, cursor) + input.slice(cursor + 1);
          break;
        case "":
        case "\b":
          if (cursor > 0) {
            input = input.slice(0, cursor - 1) + input.slice(cursor);
            cursor--;
            menuIdx = 0;
          }
          break;
        case "\r":
        case `
`: {
          if (menu && menu.kind === "slash" && input.trim() === menu.items[menuIdx]?.value.replace(/ $/, "") && !SLASH_COMMANDS.includes(input.trim())) {
            input = menu.items[menuIdx].value + " ";
            cursor = input.length;
            break;
          }
          if (busy)
            break;
          const line = input;
          input = "";
          cursor = 0;
          menuIdx = 0;
          handleLine(line).then(() => {
            if (quit)
              finish();
            else
              render();
          });
          break;
        }
        case "\x1B\r":
        case `
`:
          input = input.slice(0, cursor) + `
` + input.slice(cursor);
          cursor++;
          break;
        default: {
          const text = s.replace(/\x1b\[[<>=?0-9;]*[@-~]/g, "").replace(/\x1b[\s\S]?/g, "").replace(/[\x00-\x08\x0b-\x1f\x7f]/g, "");
          if (text) {
            input = input.slice(0, cursor) + text + input.slice(cursor);
            cursor += text.length;
            menuIdx = 0;
          }
        }
      }
      render();
    }
  });
}
var THEMES, SLASH_COMMANDS, SLASH_DESC, COLOR, c = (code) => COLOR ? code : "", R, B, DIM, GREEN, RED, YEL, CYAN, WHITE, strip = (s) => s.replace(/\x1b\[[0-9;]*m/g, ""), visWidth = (s) => textWidth(strip(s)), LOGO, LOGO_SMALL;
var init_src2 = __esm(() => {
  init_engine();
  init_extensions();
  init_providers();
  init_tools();
  init_term();
  init_term();
  THEMES = {
    dark: { accent: "\x1B[38;5;255m", muted: "\x1B[38;5;245m", bg: "" },
    light: { accent: "\x1B[38;5;16m", muted: "\x1B[38;5;240m", bg: "" },
    mono: { accent: "", muted: "\x1B[2m", bg: "" }
  };
  SLASH_COMMANDS = [
    "/help",
    "/init",
    "/models",
    "/agents",
    "/sessions",
    "/resume",
    "/new",
    "/clear",
    "/undo",
    "/redo",
    "/compact",
    "/share",
    "/unshare",
    "/export",
    "/themes",
    "/editor",
    "/details",
    "/thinking",
    "/connect",
    "/status",
    "/cost",
    "/diff",
    "/doctor",
    "/tools",
    "/skills",
    "/mcp",
    "/permissions",
    "/config",
    "/commands",
    "/exit"
  ];
  SLASH_DESC = {
    "/help": "show commands & shortcuts",
    "/init": "create AGENTS.md",
    "/models": "switch model",
    "/agents": "switch agent",
    "/sessions": "resume a session",
    "/new": "new session",
    "/undo": "undo last change",
    "/redo": "redo",
    "/compact": "compact context",
    "/share": "share session",
    "/unshare": "unshare",
    "/export": "export markdown",
    "/themes": "cycle theme",
    "/editor": "compose in $EDITOR",
    "/details": "expand/collapse tool output",
    "/resume": "resume a previous session",
    "/clear": "clear and start fresh",
    "/status": "model, tokens, cost, session",
    "/cost": "token usage and cost",
    "/diff": "working-tree diff",
    "/doctor": "diagnose install/config",
    "/tools": "list built-in tools",
    "/skills": "list discovered skills",
    "/mcp": "list MCP servers",
    "/permissions": "effective permission rules",
    "/config": "effective config (redacted)",
    "/commands": "list slash commands",
    "/thinking": "toggle thinking",
    "/connect": "connect a provider",
    "/exit": "quit"
  };
  COLOR = colorEnabled(process.env, Boolean(process.stdout.isTTY));
  R = c("\x1B[0m");
  B = c("\x1B[1m");
  DIM = c("\x1B[2m");
  GREEN = c("\x1B[32m");
  RED = c("\x1B[31m");
  YEL = c("\x1B[38;5;245m");
  CYAN = c("\x1B[38;5;250m");
  WHITE = c("\x1B[38;5;255m");
  LOGO = [
    "███████╗ █████╗ ███████╗██╗   ██╗     ██████╗ ███████╗██╗   ██╗",
    "██╔════╝██╔══██╗██╔════╝╚██╗ ██╔╝     ██╔══██╗██╔════╝██║   ██║",
    "█████╗  ███████║███████╗ ╚████╔╝      ██║  ██║█████╗  ██║   ██║",
    "██╔══╝  ██╔══██║╚════██║  ╚██╔╝       ██║  ██║██╔══╝  ╚██╗ ██╔╝",
    "███████╗██║  ██║███████║   ██║        ██████╔╝███████╗ ╚████╔╝ ",
    "╚══════╝╚═╝  ╚═╝╚══════╝   ╚═╝        ╚═════╝ ╚══════╝  ╚═══╝  "
  ];
  LOGO_SMALL = ["┌─ easy_dev ─────────────────────────────┐", "│  terminal AI coding agent              │", "└────────────────────────────────────────┘"];
});

// packages/core/src/node-compat.ts
import { spawn as nodeSpawn } from "node:child_process";
import { createServer } from "node:http";
import { readFile, writeFile } from "node:fs/promises";
import { accessSync, constants } from "node:fs";
import { delimiter, join } from "node:path";
import { Readable } from "node:stream";
var g = globalThis;
if (!g.Bun) {
  const toWeb = (s) => s ? Readable.toWeb(s) : new ReadableStream({ start: (c) => c.close() });
  g.Bun = {
    spawn(argv, opts = {}) {
      const child = nodeSpawn(argv[0], argv.slice(1), {
        cwd: opts.cwd,
        env: opts.env ?? process.env,
        stdio: [
          opts.stdin === "inherit" ? "inherit" : "pipe",
          opts.stdout === "inherit" ? "inherit" : opts.stdout === "ignore" ? "ignore" : "pipe",
          opts.stderr === "inherit" ? "inherit" : opts.stderr === "ignore" ? "ignore" : "pipe"
        ]
      });
      const exited = new Promise((res) => {
        child.on("error", () => res(127));
        child.on("close", (code) => res(code ?? 1));
      });
      const signal = opts.signal;
      if (signal)
        signal.addEventListener("abort", () => child.kill(), { once: true });
      return {
        pid: child.pid,
        exited,
        kill: () => child.kill(),
        stdout: toWeb(child.stdout),
        stderr: toWeb(child.stderr),
        stdin: { write: (s) => {
          child.stdin?.write(s);
        }, end: async () => {
          child.stdin?.end();
        } }
      };
    },
    which(cmd) {
      if (cmd.includes("/")) {
        try {
          accessSync(cmd, constants.X_OK);
          return cmd;
        } catch {
          return null;
        }
      }
      for (const dir of (process.env.PATH ?? "").split(delimiter)) {
        const p = join(dir, cmd);
        try {
          accessSync(p, constants.X_OK);
          return p;
        } catch {}
      }
      return null;
    },
    file: (path) => ({ text: () => readFile(path, "utf8") }),
    write: (path, data) => writeFile(path, data),
    serve(opts) {
      const srv = createServer(async (req, res) => {
        try {
          const chunks = [];
          for await (const c of req)
            chunks.push(c);
          const body = Buffer.concat(chunks);
          const request = new Request(`http://${req.headers.host ?? "127.0.0.1"}${req.url}`, {
            method: req.method,
            headers: req.headers,
            body: ["GET", "HEAD"].includes(req.method ?? "GET") || !body.length ? undefined : body
          });
          const response = await opts.fetch(request);
          res.writeHead(response.status, Object.fromEntries(response.headers.entries()));
          if (response.body)
            for await (const c of response.body)
              res.write(c);
          res.end();
        } catch (e) {
          res.writeHead(500);
          res.end(String(e));
        }
      });
      srv.listen(opts.port ?? 4096, opts.hostname ?? "127.0.0.1");
      return { port: opts.port ?? 4096, hostname: opts.hostname ?? "127.0.0.1", stop: () => srv.close() };
    }
  };
}

// packages/core/src/cli.ts
import { existsSync as existsSync18, mkdirSync as mkdirSync11, readFileSync as readFileSync14, writeFileSync as writeFileSync7 } from "fs";
import { join as join22, resolve as resolve5 } from "path";

// packages/core/src/auth.ts
init_config();
import { chmodSync, existsSync as existsSync2, mkdirSync, readFileSync as readFileSync2, writeFileSync } from "node:fs";
import { join as join3 } from "node:path";
function authPath() {
  return join3(dataDir(), "auth.json");
}
function loadAuth() {
  try {
    return existsSync2(authPath()) ? JSON.parse(readFileSync2(authPath(), "utf8")) : {};
  } catch {
    return {};
  }
}
function saveAuth(auth) {
  mkdirSync(dataDir(), { recursive: true });
  writeFileSync(authPath(), JSON.stringify(auth, null, 2));
  chmodSync(authPath(), 384);
}
function setCredential(provider, cred) {
  const a = loadAuth();
  a[provider] = cred;
  saveAuth(a);
}
function removeCredential(provider) {
  const a = loadAuth();
  if (!a[provider])
    return false;
  delete a[provider];
  saveAuth(a);
  return true;
}

// packages/core/src/config.ts
init_zod();
import { existsSync as existsSync3, readFileSync as readFileSync3 } from "node:fs";
import { homedir as homedir2 } from "node:os";
import { join as join4 } from "node:path";
var PermissionRule2 = union([_enum(["allow", "ask", "deny"]), record(string2(), _enum(["allow", "ask", "deny"]))]);
var ConfigSchema2 = object({
  $schema: string2().optional(),
  model: string2().optional(),
  small_model: string2().optional(),
  provider: record(string2(), object({
    baseURL: string2().optional(),
    apiKey: string2().optional(),
    headers: record(string2(), string2()).optional(),
    options: record(string2(), unknown()).optional(),
    models: record(string2(), object({
      temperature: number2().optional(),
      top_p: number2().optional(),
      reasoningEffort: string2().optional(),
      maxTokens: number2().optional()
    }).passthrough()).optional()
  }).passthrough()).optional(),
  agent: record(string2(), object({
    description: string2().optional(),
    mode: _enum(["primary", "subagent", "all"]).optional(),
    model: string2().optional(),
    temperature: number2().optional(),
    prompt: string2().optional(),
    tools: record(string2(), boolean2()).optional(),
    permission: record(string2(), PermissionRule2).optional(),
    disable: boolean2().optional()
  }).passthrough()).optional(),
  command: record(string2(), object({ template: string2(), description: string2().optional(), agent: string2().optional(), model: string2().optional() }).passthrough()).optional(),
  mcp: record(string2(), object({
    type: _enum(["local", "remote"]).default("local"),
    command: array(string2()).optional(),
    url: string2().optional(),
    headers: record(string2(), string2()).optional(),
    environment: record(string2(), string2()).optional(),
    enabled: boolean2().default(true),
    timeout: number2().optional()
  }).passthrough()).optional(),
  permission: record(string2(), PermissionRule2).optional(),
  tools: record(string2(), boolean2()).optional(),
  formatter: union([boolean2(), record(string2(), object({ command: array(string2()), extensions: array(string2()) }))]).optional(),
  lsp: union([boolean2(), record(string2(), object({ command: array(string2()), extensions: array(string2()) }))]).optional(),
  instructions: array(string2()).optional(),
  keybinds: record(string2(), string2()).optional(),
  theme: string2().optional(),
  share: _enum(["manual", "auto", "disabled"]).optional(),
  autoupdate: boolean2().optional(),
  plugin: array(string2()).optional(),
  disabled_providers: array(string2()).optional(),
  server: object({ port: number2().optional(), hostname: string2().optional(), password: string2().optional() }).optional(),
  compaction: object({ auto: boolean2().default(true), threshold: number2().default(0.85) }).optional(),
  telemetry: boolean2().default(false)
}).passthrough();
function configDir2() {
  return process.env.XDG_CONFIG_HOME ? join4(process.env.XDG_CONFIG_HOME, "easydev") : join4(homedir2(), ".config", "easydev");
}
function parseJSONC2(text) {
  const stripped = text.replace(/\/\/[^\n]*/g, "").replace(/\/\*[\s\S]*?\*\//g, "").replace(/,(\s*[}\]])/g, "$1");
  return JSON.parse(stripped);
}
function substitute2(value, baseDir) {
  if (typeof value === "string") {
    return value.replace(/\{env:([A-Za-z_][A-Za-z0-9_]*)\}/g, (_, k) => process.env[k] ?? "").replace(/\{file:([^}]+)\}/g, (_, p) => {
      try {
        return readFileSync3(join4(baseDir, p), "utf8").trim();
      } catch {
        return "";
      }
    });
  }
  if (Array.isArray(value))
    return value.map((v) => substitute2(v, baseDir));
  if (value && typeof value === "object")
    return Object.fromEntries(Object.entries(value).map(([k, v]) => [k, substitute2(v, baseDir)]));
  return value;
}
function deepMerge2(a, b) {
  const out = { ...a };
  for (const [k, v] of Object.entries(b)) {
    if (v && typeof v === "object" && !Array.isArray(v) && out[k] && typeof out[k] === "object" && !Array.isArray(out[k]))
      out[k] = deepMerge2(out[k], v);
    else
      out[k] = v;
  }
  return out;
}
function readConfigFile2(path) {
  if (!existsSync3(path))
    return {};
  try {
    return substitute2(parseJSONC2(readFileSync3(path, "utf8")), join4(path, ".."));
  } catch (e) {
    throw new Error(`Invalid config ${path}: ${e.message}. Fix the JSON/JSONC syntax.`);
  }
}
function loadConfig2(cwd) {
  let cfg = {};
  cfg = deepMerge2(cfg, readConfigFile2(join4(configDir2(), "easydev.json")));
  cfg = deepMerge2(cfg, readConfigFile2(join4(configDir2(), "easydev.jsonc")));
  if (process.env.EASYDEV_CONFIG)
    cfg = deepMerge2(cfg, readConfigFile2(process.env.EASYDEV_CONFIG));
  cfg = deepMerge2(cfg, readConfigFile2(join4(cwd, "easydev.json")));
  cfg = deepMerge2(cfg, readConfigFile2(join4(cwd, "easydev.jsonc")));
  cfg = deepMerge2(cfg, readConfigFile2(join4(cwd, ".easydev", "easydev.json")));
  if (process.env.EASYDEV_CONFIG_CONTENT)
    cfg = deepMerge2(cfg, JSON.parse(process.env.EASYDEV_CONFIG_CONTENT));
  const parsed = ConfigSchema2.safeParse(cfg);
  if (!parsed.success)
    throw new Error(`Config validation failed: ${parsed.error.issues.map((i) => `${i.path.join(".")}: ${i.message}`).join("; ")}`);
  return parsed.data;
}

// packages/core/src/engine.ts
init_agents();
init_config();
init_extensions();
init_llm();
init_lsp();
init_mcp();
init_permissions();
init_providers();
init_session();
init_snapshot();
init_tools();

class Engine {
  root;
  config;
  store = new Store;
  agents;
  plugins = [];
  mcpClients = [];
  mcpTools = [];
  lsp;
  snapshots;
  todos = new Map;
  constructor(root, config) {
    this.root = root;
    this.config = config ?? loadConfig(root);
    this.agents = loadAgents(root, this.config);
    this.lsp = new LspManager(root, this.config);
    this.snapshots = new Snapshots(root);
  }
  async init() {
    this.plugins = await loadPlugins(this.root, this.config);
    for (const p of this.plugins)
      if (p.hooks.config)
        this.config = p.hooks.config(this.config);
    const mcp = await loadMcpTools(this.config);
    this.mcpTools = mcp.tools;
    this.mcpClients = mcp.clients;
  }
  close() {
    for (const c of this.mcpClients)
      c.close();
    this.lsp.close();
  }
  agent(name = "build") {
    const found = this.agents.find((a) => a.name === name);
    if (!found)
      throw new Error(`Unknown agent "${name}". Available: ${this.agents.map((a) => a.name).join(", ")}`);
    return found;
  }
  toolsFor(agent) {
    const all = [...builtinTools(), ...this.mcpTools, ...this.plugins.flatMap((p) => p.tools ?? [])];
    return all.filter((t) => {
      if (this.config.tools?.[t.name] === false)
        return false;
      if (agent.tools?.[t.name] === false)
        return false;
      return true;
    });
  }
  defaultModel(agent, session) {
    return session?.model ?? agent.model ?? this.config.model ?? "easydev/easydev-free-code";
  }
  async prompt(sessionID, text, opts = {}) {
    const session = this.store.getSession(sessionID);
    if (!session)
      throw new Error(`Session not found: ${sessionID}`);
    const agent = this.agent(opts.agent ?? session.agent);
    const modelRef = opts.model ?? this.defaultModel(agent, session);
    const emit = (type, data) => {
      opts.onEvent?.({ type, sessionID, data });
      for (const p of this.plugins)
        p.hooks.event?.({ type, data });
    };
    for (const p of this.plugins)
      if (p.hooks["chat.message"])
        text = await p.hooks["chat.message"](text);
    await this.snapshots.track();
    this.store.addMessage(sessionID, "user", text);
    if (session.title === "New session")
      this.store.updateSession(sessionID, { title: await this.makeTitle(text) });
    await this.maybeCompact(sessionID, modelRef, emit);
    const skills = discoverSkills(this.root);
    const system = [
      agent.prompt,
      loadContextFiles(this.root, this.config),
      repoMap(this.root, walk(this.root)),
      skills.length ? `Available skills (load with skill tool): ${skills.map((s) => `${s.name} — ${s.description}`).join("; ")}` : ""
    ].filter(Boolean).join(`

`);
    const history = [
      { role: "system", content: system },
      ...this.store.messages(sessionID).map((m) => ({
        role: m.role,
        content: m.content,
        toolCalls: m.toolCalls?.calls,
        toolCallID: m.toolCalls?.id,
        name: m.toolCalls?.name
      }))
    ];
    if (opts.images?.length)
      history[history.length - 1].images = opts.images;
    const rules = { ...agent.permission, ...this.config.permission ?? {} };
    const gate = new PermissionGate(rules, this.root, opts.auto ? async () => "always" : async (tool, target, detail) => {
      for (const p of this.plugins) {
        const verdict = await p.hooks["permission.ask"]?.(tool, target);
        if (verdict === "allow")
          return "once";
        if (verdict === "deny")
          return "reject";
      }
      emit("permission.asked", { tool, target, detail });
      return opts.ask ? opts.ask(tool, target, detail) : "reject";
    }, opts.signal);
    if (!this.todos.has(sessionID))
      this.todos.set(sessionID, this.store.getTodos(sessionID));
    const tools = this.toolsFor(agent);
    const ctx = {
      root: this.root,
      gate,
      sessionID,
      todos: this.todos.get(sessionID),
      signal: opts.signal,
      askQuestion: opts.askQuestion,
      onEvent: (type, data) => {
        if (type === "todo.updated")
          this.store.setTodos(sessionID, data);
        emit(type, data);
      },
      loadSkill: async (name) => {
        const skill = skills.find((s) => s.name === name);
        if (!skill)
          throw new Error(`Skill not found: ${name}. Available: ${skills.map((s) => s.name).join(", ")}`);
        return skill.content;
      },
      lsp: (op, args) => this.lsp.request(op, args),
      runTask: async (subagent, promptText) => {
        const child = this.store.createSession(this.root, subagent, modelRef, sessionID);
        emit("session.child", { childID: child.id, agent: subagent });
        const result = await this.prompt(child.id, promptText, { ...opts, agent: subagent });
        return result.content;
      }
    };
    const llm = new LLM(modelRef, this.config);
    const modelInfo = findModel(loadProviders(), modelRef)?.model;
    let finalContent = "";
    for (let step = 0;step < 50; step++) {
      if (opts.signal?.aborted)
        throw new Error("Interrupted");
      const result = await llm.chat(history, tools, (token) => emit("message.token", { token }), { temperature: agent.temperature, signal: opts.signal });
      const cost = modelInfo ? costOf(modelInfo, result.inputTokens, result.outputTokens) : 0;
      const fresh = this.store.getSession(sessionID);
      this.store.updateSession(sessionID, {
        cost: fresh.cost + cost,
        inputTokens: fresh.inputTokens + result.inputTokens,
        outputTokens: fresh.outputTokens + result.outputTokens
      });
      history.push({ role: "assistant", content: result.content, toolCalls: result.toolCalls });
      this.store.addMessage(sessionID, "assistant", result.content, result.toolCalls.length ? { calls: result.toolCalls } : undefined);
      if (!result.toolCalls.length) {
        finalContent = result.content;
        break;
      }
      for (const call of result.toolCalls) {
        if (opts.signal?.aborted)
          throw new Error("Interrupted");
        emit("tool.called", call);
        const tool = tools.find((t) => t.name === call.name);
        let output;
        try {
          if (!tool)
            throw new Error(`Unknown tool: ${call.name}`);
          const parsed = tool.schema.safeParse(call.args);
          if (!parsed.success)
            throw new Error(`Invalid args for ${call.name}: ${parsed.error.issues.map((i) => i.message).join("; ")}`);
          for (const p of this.plugins)
            await p.hooks["tool.execute.before"]?.(call.name, call.args);
          output = await tool.execute(call.args, ctx);
          for (const p of this.plugins)
            await p.hooks["tool.execute.after"]?.(call.name, output);
          if (["write", "edit", "multiedit"].includes(call.name) && typeof call.args.filePath === "string")
            await formatFile(this.root, call.args.filePath, this.config);
        } catch (e) {
          output = `Error: ${e.message}`;
        }
        emit("tool.result", { id: call.id, name: call.name, output: output.slice(0, 2000) });
        history.push({ role: "tool", content: output, toolCallID: call.id, name: call.name });
        this.store.addMessage(sessionID, "tool", output, { id: call.id, name: call.name });
      }
    }
    await this.snapshots.track();
    emit("session.idle", {});
    return { content: finalContent, session: this.store.getSession(sessionID) };
  }
  async makeTitle(text) {
    const fallback = text.split(`
`)[0].slice(0, 60);
    if (!this.config.small_model)
      return fallback;
    try {
      const llm = new LLM(this.config.small_model, this.config);
      const r = await llm.chat([{ role: "user", content: `Title (max 6 words) for: ${text.slice(0, 500)}` }], []);
      return r.content.trim().slice(0, 60) || fallback;
    } catch {
      return fallback;
    }
  }
  async compact(sessionID, modelRef) {
    const msgs = this.store.messages(sessionID);
    if (msgs.length < 4)
      return "Nothing to compact";
    const transcript = msgs.map((m) => `${m.role}: ${m.content}`).join(`
`).slice(0, 60000);
    let summary;
    try {
      const llm = new LLM(modelRef ?? this.config.small_model ?? this.config.model ?? "easydev/easydev-free-code", this.config);
      summary = (await llm.chat([{ role: "user", content: `Summarize this coding session, keeping decisions, files changed and open tasks:
${transcript}` }], [])).content;
    } catch {
      summary = transcript.slice(0, 2000);
    }
    const session = this.store.getSession(sessionID);
    const fresh = this.store.createSession(session.directory, session.agent, session.model, session.parentID);
    this.store.updateSession(fresh.id, { title: session.title });
    this.store.addMessage(fresh.id, "system", `Compacted summary of previous session:
${summary}`);
    return fresh.id;
  }
  async maybeCompact(sessionID, modelRef, emit) {
    if (this.config.compaction?.auto === false)
      return;
    const context = findModel(loadProviders(), modelRef)?.model.context ?? 128000;
    const chars = this.store.messages(sessionID).reduce((n, m) => n + m.content.length, 0);
    if (chars / 4 > context * (this.config.compaction?.threshold ?? 0.85)) {
      const newID = await this.compact(sessionID, modelRef);
      emit("session.compacted", { newSessionID: newID });
    }
  }
}

// packages/core/src/catalog.ts
var SLASH_COMMANDS_CATALOG = [
  { name: "help", description: "List slash commands and keys", status: "implemented", cli: "easydev commands", origin: "opencode" },
  { name: "init", description: "Generate AGENTS.md for this project", status: "implemented", origin: "opencode" },
  { name: "models", description: "List available provider/model pairs", status: "implemented", cli: "easydev models", origin: "opencode" },
  { name: "agents", description: "List primary agents and subagents", status: "implemented", cli: "easydev agent list", origin: "claude-code" },
  { name: "sessions", aliases: ["resume"], description: "Resume a previous session (picker)", status: "implemented", cli: "easydev session list", origin: "opencode" },
  { name: "new", description: "Start a new session", status: "implemented", origin: "opencode" },
  { name: "undo", description: "Undo last snapshot (git shadow index)", status: "implemented", origin: "opencode" },
  { name: "redo", description: "Redo an undone snapshot", status: "implemented", origin: "opencode" },
  { name: "compact", description: "Summarize the session into a fresh one", status: "implemented", origin: "opencode" },
  { name: "share", description: "Create a read-only share link (own server)", status: "implemented", cli: "easydev session share <id>", origin: "opencode" },
  { name: "unshare", description: "Revoke the share link", status: "implemented", cli: "easydev session unshare <id>", origin: "opencode" },
  { name: "export", description: "Export the session as markdown", usage: "/export", status: "implemented", cli: "easydev export <id> [--markdown]", origin: "opencode" },
  { name: "themes", description: "Cycle TUI themes", status: "implemented", origin: "opencode" },
  { name: "editor", description: "Compose the prompt in $EDITOR", status: "implemented", origin: "opencode" },
  { name: "details", description: "Toggle tool-call details", status: "implemented", origin: "opencode" },
  { name: "thinking", description: "Toggle thinking display", status: "implemented", origin: "opencode" },
  { name: "connect", description: "How to connect a provider (auth login)", status: "implemented", cli: "easydev auth login <provider>", origin: "opencode" },
  { name: "exit", aliases: ["quit"], description: "Exit the TUI", status: "implemented", origin: "opencode" },
  { name: "review", description: "Review the working-tree diff for bugs", usage: "/review [focus]", status: "implemented", cli: 'easydev run "/review"', origin: "codex" },
  { name: "security-review", description: "Security review of the working-tree diff", usage: "/security-review [focus]", status: "implemented", cli: 'easydev run "/security-review"', origin: "claude-code" },
  { name: "commit", description: "Stage and commit with a generated message", usage: "/commit [hint]", status: "implemented", cli: 'easydev run "/commit"', origin: "claude-code" },
  { name: "diff", description: "Show working-tree diff incl. untracked files", status: "implemented", cli: "easydev diff", origin: "codex" },
  { name: "doctor", description: "Diagnose install, config, providers, MCP, skills", status: "implemented", cli: "easydev doctor", origin: "claude-code" },
  { name: "status", description: "Project, git, model, agents, MCP, latest session", status: "implemented", cli: "easydev status", origin: "codex" },
  { name: "cost", aliases: ["usage"], description: "Token usage and cost across sessions", status: "implemented", cli: "easydev cost", origin: "claude-code" },
  { name: "tools", description: "List built-in tools", status: "implemented", cli: "easydev tools", origin: "easydev" },
  { name: "skills", description: "List discovered skills", status: "implemented", cli: "easydev skills list", origin: "claude-code" },
  { name: "mcp", description: "List/add/enable/disable/remove MCP servers", status: "implemented", cli: "easydev mcp list", origin: "claude-code" },
  { name: "permissions", aliases: ["approvals"], description: "Show effective permission rules for an agent", status: "implemented", cli: "easydev permissions [--agent plan]", origin: "claude-code" },
  { name: "config", description: "Show effective config (secrets redacted)", status: "implemented", cli: "easydev config", origin: "claude-code" },
  { name: "commands", description: "List slash + custom + built-in prompt commands", status: "implemented", cli: "easydev commands", origin: "easydev" },
  { name: "clear", description: "Clear the screen and start a fresh session (= /new)", status: "implemented", origin: "claude-code" },
  { name: "memory", description: "View/edit AGENTS.md memory files", status: "planned", origin: "claude-code" },
  { name: "hooks", description: "Manage lifecycle hooks from config", status: "planned", origin: "claude-code" },
  { name: "add-dir", description: "Add an extra working directory", status: "planned", origin: "claude-code" },
  { name: "vim", description: "Vim editing mode in the TUI", status: "planned", origin: "claude-code" },
  { name: "statusline", description: "Custom status line", status: "planned", origin: "claude-code" },
  { name: "mention", description: "Fuzzy @file/@agent mention picker (type @ in the prompt)", status: "implemented", origin: "codex" },
  { name: "feedback", aliases: ["bug"], description: "File feedback/bug report", status: "planned", origin: "codex" }
];
function formatSlashCatalog(commands = SLASH_COMMANDS_CATALOG) {
  const lines = [];
  for (const status of ["implemented", "cli-only", "planned"]) {
    lines.push(`## ${status}`);
    for (const c of commands.filter((x) => x.status === status))
      lines.push(`/${c.name}${c.aliases?.length ? ` (/${c.aliases.join(", /")})` : ""}	${c.description}${c.cli ? `	[${c.cli}]` : ""}`);
  }
  return lines.join(`
`);
}

// packages/core/src/doctor.ts
init_agents();
init_auth();
init_config();
init_extensions();
init_providers();
init_snapshot();
import { existsSync as existsSync10 } from "node:fs";
import { join as join13 } from "node:path";
var SECRET_KEY = /(api[_-]?key|token|secret|password|authorization|credential)/i;
function redactConfig(value, key = "") {
  if (typeof value === "string")
    return SECRET_KEY.test(key) && value ? "***" : value;
  if (Array.isArray(value))
    return value.map((v) => redactConfig(v, key));
  if (value && typeof value === "object")
    return Object.fromEntries(Object.entries(value).map(([k, v]) => [k, redactConfig(v, k)]));
  return value;
}
function effectivePermissions(cwd, agentName = "build", config) {
  const cfg = config ?? loadConfig(cwd);
  const agent = loadAgents(cwd, cfg).find((a) => a.name === agentName);
  if (!agent)
    throw new Error(`Unknown agent "${agentName}". Run \`easydev agent list\`.`);
  return { agent: agent.name, rules: { ...agent.permission, ...cfg.permission ?? {} } };
}
async function collectDoctorReport(cwd) {
  const checks = [];
  const add = (name, status, detail) => checks.push({ name, status, detail });
  add("bun", "ok", `Bun ${process.versions.bun ?? "(not running under Bun)"} on ${process.platform}/${process.arch}`);
  add("git", Bun.which("git") ? "ok" : "warn", Bun.which("git") ? "git found (snapshots/diff available)" : "git not found — snapshots, undo/redo and /diff need it");
  add("ripgrep", Bun.which("rg") ? "ok" : "warn", Bun.which("rg") ? "rg found (fast grep)" : "rg not found — grep tool falls back to a slower scan");
  const inGit = await isGitRepo(cwd);
  add("project", inGit ? "ok" : "warn", `${cwd}${inGit ? " (git repo)" : " (not a git repo)"}`);
  add("instructions", existsSync10(join13(cwd, "AGENTS.md")) || existsSync10(join13(cwd, "CLAUDE.md")) ? "ok" : "warn", existsSync10(join13(cwd, "AGENTS.md")) ? "AGENTS.md present" : existsSync10(join13(cwd, "CLAUDE.md")) ? "CLAUDE.md present" : "no AGENTS.md — run /init in the TUI");
  let config;
  try {
    config = loadConfig(cwd);
    add("config", "ok", `config loads (global ${configDir()}, project easydev.json/.easydev/)`);
  } catch (e) {
    add("config", "fail", e.message);
  }
  if (config) {
    const providers = loadProviders();
    const auth = loadAuth2();
    const connected = providers.filter((p) => auth[p.id] || p.env.some((e) => process.env[e])).map((p) => p.id);
    const model = config.model ?? "mock/mock-1 (default)";
    add("model", config.model ? "ok" : "warn", `model: ${model}${config.small_model ? `, small_model: ${config.small_model}` : ""}`);
    add("providers", connected.length ? "ok" : "warn", connected.length ? `${connected.length} provider(s) with credentials: ${connected.slice(0, 8).join(", ")}` : "no provider credentials — `easydev auth login <provider>` or set an API-key env var (mock/local providers still work)");
    const agents = loadAgents(cwd, config);
    add("agents", "ok", agents.map((a) => `${a.name} (${a.mode})`).join(", "));
    const skills = discoverSkills(cwd);
    add("skills", "ok", skills.length ? skills.map((s) => s.name).join(", ") : "none discovered (.easydev/skill, .claude/skills, .agents/skills)");
    const commands = loadCommands(cwd, config);
    add("commands", "ok", commands.map((c) => `/${c.name}`).join(" ") || "none");
    const mcp = Object.entries(config.mcp ?? {});
    add("mcp", "ok", mcp.length ? mcp.map(([n, c]) => `${n} (${c.type}${c.enabled === false ? ", disabled" : ""})`).join(", ") : "no MCP servers configured");
    add("lsp", config.lsp === false ? "warn" : "ok", config.lsp === false ? "disabled in config" : "enabled (servers must be installed by you; no auto-download)");
    add("permissions", "ok", `build agent rules: ${JSON.stringify(effectivePermissions(cwd, "build", config).rules)}`);
  }
  add("data", "ok", `sessions/credentials under ${dataDir()}`);
  return { directory: cwd, ok: !checks.some((c) => c.status === "fail"), checks };
}
function formatDoctorReport(report) {
  const icon = { ok: "✓", warn: "!", fail: "✗" };
  return [
    `Easy Dev doctor — ${report.directory}`,
    ...report.checks.map((c) => `${icon[c.status]} ${c.name}: ${c.detail}`),
    report.ok ? "No blocking problems found." : "Blocking problems found (✗ above)."
  ].join(`
`);
}

// packages/core/src/extensions.ts
import { existsSync as existsSync11, readdirSync as readdirSync4, readFileSync as readFileSync9 } from "node:fs";
import { homedir as homedir5 } from "node:os";
import { join as join14 } from "node:path";
init_agents();
init_config();
function skillDirs2(cwd) {
  return [
    join14(homedir5(), ".claude", "skills"),
    join14(configDir(), "skill"),
    join14(cwd, ".claude", "skills"),
    join14(cwd, ".agents", "skills"),
    join14(cwd, ".opencode", "skill"),
    join14(cwd, ".easydev", "skill")
  ];
}
function discoverSkills2(cwd) {
  const byName = new Map;
  for (const dir of skillDirs2(cwd)) {
    if (!existsSync11(dir))
      continue;
    for (const entry of readdirSync4(dir, { withFileTypes: true })) {
      const path = entry.isDirectory() ? join14(dir, entry.name, "SKILL.md") : join14(dir, entry.name);
      if (!existsSync11(path) || !path.endsWith(".md"))
        continue;
      const { meta, body } = parseFrontmatter(readFileSync9(path, "utf8"));
      const name = meta.name ?? entry.name.replace(/\.md$/, "");
      byName.set(name, { name, description: meta.description ?? "", path, content: body });
    }
  }
  return [...byName.values()];
}
var BUILTIN_COMMANDS2 = [
  {
    name: "review",
    description: "Review the working-tree diff for bugs",
    agent: "plan",
    template: `Review the current working-tree changes for bugs, regressions and missing tests. Focus: $ARGUMENTS

Diff:
!\`git diff HEAD\`

Report findings by severity with file:line. Do not edit files.`
  },
  {
    name: "security-review",
    description: "Security review of the working-tree diff",
    agent: "plan",
    template: `Security-review the current working-tree changes: injection, authz, secret handling, unsafe deserialization, SSRF, path traversal. Focus: $ARGUMENTS

Diff:
!\`git diff HEAD\`

Report findings by severity with file:line. Do not edit files.`
  },
  {
    name: "commit",
    description: "Stage and commit with a generated message",
    template: "Inspect `git status` and `git diff HEAD`, then stage the relevant changes and create one commit with a concise conventional message. Hint: $ARGUMENTS\nDo not push. If nothing is changed, say so."
  }
];
function loadCommands2(cwd, config) {
  const commands = [];
  for (const dir of [join14(configDir(), "command"), join14(cwd, ".easydev", "command")]) {
    if (!existsSync11(dir))
      continue;
    for (const f of readdirSync4(dir).filter((x) => x.endsWith(".md"))) {
      const { meta, body } = parseFrontmatter(readFileSync9(join14(dir, f), "utf8"));
      commands.push({ name: f.replace(/\.md$/, ""), description: meta.description ?? "", agent: meta.agent, model: meta.model, template: body });
    }
  }
  for (const [name, c] of Object.entries(config.command ?? {}))
    commands.push({ name, description: c.description ?? "", agent: c.agent, model: c.model, template: c.template });
  for (const builtin of BUILTIN_COMMANDS2)
    if (!commands.some((c) => c.name === builtin.name))
      commands.push(builtin);
  return commands;
}
async function expandCommand2(cmd, argsText, cwd) {
  const args = argsText.split(/\s+/).filter(Boolean);
  let out = cmd.template.replace(/\$ARGUMENTS/g, argsText).replace(/\$(\d+)/g, (_, n) => args[Number(n) - 1] ?? "");
  out = out.replace(/@([\w./-]+)/g, (whole, path) => {
    const full = join14(cwd, path);
    return existsSync11(full) ? `
<file path="${path}">
${readFileSync9(full, "utf8")}
</file>
` : whole;
  });
  for (const match of [...out.matchAll(/!`([^`]+)`/g)]) {
    const proc = Bun.spawn(["bash", "-lc", match[1]], { cwd, stdout: "pipe", stderr: "pipe" });
    const text = await new Response(proc.stdout).text();
    await proc.exited;
    out = out.replace(match[0], text.trim());
  }
  return out;
}

// packages/core/src/snapshot.ts
init_config();
import { existsSync as existsSync12, mkdirSync as mkdirSync7 } from "node:fs";
import { join as join15 } from "node:path";
async function git2(root, args, env = {}) {
  const proc = Bun.spawn(["git", ...args], { cwd: root, stdout: "pipe", stderr: "pipe", env: { ...process.env, ...env } });
  const out = await new Response(proc.stdout).text();
  await new Response(proc.stderr).text();
  return { code: await proc.exited, out: out.trim() };
}
async function isGitRepo2(root) {
  return (await git2(root, ["rev-parse", "--is-inside-work-tree"])).code === 0;
}

class Snapshots2 {
  root;
  stack = [];
  redoStack = [];
  constructor(root) {
    this.root = root;
  }
  indexEnv() {
    const dir = join15(dataDir(), "snapshots");
    mkdirSync7(dir, { recursive: true });
    return { GIT_INDEX_FILE: join15(dir, Buffer.from(this.root).toString("hex").slice(0, 32) + ".index") };
  }
  async track() {
    if (!await isGitRepo2(this.root))
      return;
    const env = this.indexEnv();
    await git2(this.root, ["add", "-A"], env);
    const tree = await git2(this.root, ["write-tree"], env);
    if (tree.code !== 0)
      return;
    const commit = await git2(this.root, ["commit-tree", tree.out, "-m", "easydev snapshot"], { ...env, GIT_AUTHOR_NAME: "easydev", GIT_AUTHOR_EMAIL: "easydev@local", GIT_COMMITTER_NAME: "easydev", GIT_COMMITTER_EMAIL: "easydev@local" });
    if (commit.code === 0) {
      this.stack.push(commit.out);
      this.redoStack = [];
      return commit.out;
    }
    return;
  }
  async restore(hash) {
    const env = this.indexEnv();
    const read = await git2(this.root, ["read-tree", hash], env);
    if (read.code !== 0)
      return false;
    const checkout = await git2(this.root, ["checkout-index", "-f", "-a"], env);
    return checkout.code === 0;
  }
  async undo() {
    const current = this.stack.pop();
    if (!current)
      return false;
    const prev = this.stack[this.stack.length - 1];
    if (!prev) {
      this.stack.push(current);
      return false;
    }
    this.redoStack.push(current);
    return this.restore(prev);
  }
  async redo() {
    const next = this.redoStack.pop();
    if (!next)
      return false;
    this.stack.push(next);
    return this.restore(next);
  }
  async diff(hash) {
    if (!await isGitRepo2(this.root))
      return "";
    const tracked = await git2(this.root, ["diff", hash ?? "HEAD"]);
    let out = tracked.code === 0 ? tracked.out : (await git2(this.root, ["diff"])).out;
    if (!hash) {
      const untracked = (await git2(this.root, ["ls-files", "--others", "--exclude-standard"])).out.split(`
`).filter(Boolean).slice(0, 50);
      for (const file of untracked) {
        let body = "";
        try {
          const text = await Bun.file(join15(this.root, file)).text();
          body = text.split(`
`).slice(0, 200).map((l) => "+" + l).join(`
`);
        } catch {
          body = "+(binary or unreadable)";
        }
        out += `${out ? `
` : ""}diff --git a/${file} b/${file}
new file
--- /dev/null
+++ b/${file}
${body}`;
      }
    }
    return out;
  }
}

// packages/core/src/tools.ts
init_zod();
import { existsSync as existsSync13, mkdirSync as mkdirSync8, readFileSync as readFileSync10, readdirSync as readdirSync5, statSync as statSync2, writeFileSync as writeFileSync5 } from "node:fs";
import { dirname as dirname2, join as join16, relative as relative2, resolve as resolve3, sep as sep3 } from "node:path";
var MAX_OUTPUT2 = 30000;
function truncate2(text, max = MAX_OUTPUT2) {
  return text.length <= max ? text : text.slice(0, max) + `
… [truncated ${text.length - max} chars]`;
}
function gitignorePatterns2(root) {
  const out = ["node_modules", ".git", "dist", ".easydev"];
  try {
    out.push(...readFileSync10(join16(root, ".gitignore"), "utf8").split(`
`).map((l) => l.trim()).filter((l) => l && !l.startsWith("#") && !l.startsWith("!")));
  } catch {}
  return out;
}
function isIgnored2(rel, patterns) {
  return patterns.some((p) => {
    const clean = p.replace(/^\//, "").replace(/\/$/, "");
    return rel === clean || rel.startsWith(clean + "/") || rel.split("/").includes(clean) || clean.includes("*") && new RegExp("^" + clean.split("*").join(".*") + "$").test(rel);
  });
}
function walk2(root, dir = root, depth = 0, out = []) {
  if (depth > 12 || out.length > 20000)
    return out;
  const patterns = gitignorePatterns2(root);
  let entries = [];
  try {
    entries = readdirSync5(dir);
  } catch {
    return out;
  }
  for (const name of entries) {
    const full = join16(dir, name);
    const rel = relative2(root, full).split(sep3).join("/");
    if (isIgnored2(rel, patterns))
      continue;
    try {
      if (statSync2(full).isDirectory())
        walk2(root, full, depth + 1, out);
      else
        out.push(rel);
    } catch {}
  }
  return out;
}
function globToRegExp2(glob) {
  let re = "";
  for (let i = 0;i < glob.length; i++) {
    if (glob.startsWith("**/", i)) {
      re += "(?:.*/)?";
      i += 2;
    } else if (glob.startsWith("**", i)) {
      re += ".*";
      i += 1;
    } else if (glob[i] === "*")
      re += "[^/]*";
    else if (glob[i] === "?")
      re += "[^/]";
    else
      re += glob[i].replace(/[.+^${}()|[\]\\]/g, "\\$&");
  }
  return new RegExp("^" + re + "$");
}
async function guard2(ctx, tool, target, pathArg, detail) {
  if (ctx.signal?.aborted)
    throw new Error("Interrupted");
  const res = await ctx.gate.check(tool, target, pathArg, detail);
  if (!res.ok)
    throw new Error(res.reason);
}
function shellArgv2(command, platform = process.platform) {
  return platform === "win32" ? ["cmd", "/c", command] : ["bash", "-lc", command];
}
var MAX_DIFF_LINES2 = 60;
function diffPreview2(path, before, after) {
  const oldLines = before === null ? [] : before.split(`
`);
  const newLines = after.split(`
`);
  const out = [`--- ${before === null ? "/dev/null" : "a/" + path}`, `+++ b/${path}`];
  let start = 0;
  while (start < oldLines.length && start < newLines.length && oldLines[start] === newLines[start])
    start++;
  let endOld = oldLines.length, endNew = newLines.length;
  while (endOld > start && endNew > start && oldLines[endOld - 1] === newLines[endNew - 1]) {
    endOld--;
    endNew--;
  }
  const ctxFrom = Math.max(0, start - 2);
  for (let i = ctxFrom;i < start; i++)
    out.push(" " + oldLines[i]);
  for (let i = start;i < endOld; i++)
    out.push("-" + oldLines[i]);
  for (let i = start;i < endNew; i++)
    out.push("+" + newLines[i]);
  for (let i = endOld;i < Math.min(oldLines.length, endOld + 2); i++)
    out.push(" " + oldLines[i]);
  if (out.length > MAX_DIFF_LINES2 + 2)
    return [...out.slice(0, MAX_DIFF_LINES2 + 2), `… diff truncated (${out.length - MAX_DIFF_LINES2 - 2} more lines)`].join(`
`);
  return out.join(`
`);
}
var s2 = string2();
function builtinTools2() {
  return [
    {
      name: "bash",
      description: "Run a shell command in the project root. Supports timeout (ms).",
      schema: object({ command: s2, timeout: number2().optional(), workdir: s2.optional() }),
      async execute(args, ctx) {
        const command = String(args.command);
        await guard2(ctx, "bash", command);
        const proc = Bun.spawn(shellArgv2(command), { cwd: args.workdir ? resolve3(ctx.root, String(args.workdir)) : ctx.root, stdout: "pipe", stderr: "pipe", signal: ctx.signal });
        const timeout = Number(args.timeout ?? 120000);
        const timer = setTimeout(() => proc.kill(), timeout);
        const [out, err, code] = await Promise.all([new Response(proc.stdout).text(), new Response(proc.stderr).text(), proc.exited]);
        clearTimeout(timer);
        return truncate2(`exit ${code}
${out}${err ? `
[stderr]
` + err : ""}`);
      }
    },
    {
      name: "read",
      description: "Read a file (optional offset/limit lines). Binary and >1MB files are rejected safely.",
      schema: object({ filePath: s2, offset: number2().optional(), limit: number2().optional() }),
      async execute(args, ctx) {
        const path = String(args.filePath);
        await guard2(ctx, "read", path, path);
        const full = resolve3(ctx.root, path);
        if (!existsSync13(full))
          throw new Error(`File not found: ${path}. Use glob/list to find files.`);
        const st = statSync2(full);
        if (st.isDirectory())
          return readdirSync5(full).join(`
`);
        if (st.size > 1024 * 1024)
          throw new Error(`File too large (${st.size} bytes): ${path}. Read a range with offset/limit via bash sed, or grep it.`);
        const buf = readFileSync10(full);
        if (buf.includes(0))
          throw new Error(`Binary file: ${path}`);
        const lines = buf.toString("utf8").split(`
`);
        const offset = Number(args.offset ?? 1) - 1, limit = Number(args.limit ?? 2000);
        return truncate2(lines.slice(offset, offset + limit).map((l, i) => `${offset + i + 1}: ${l}`).join(`
`));
      }
    },
    {
      name: "write",
      description: "Write a whole file (creates parent dirs).",
      schema: object({ filePath: s2, content: s2 }),
      async execute(args, ctx) {
        const path = String(args.filePath);
        const full = resolve3(ctx.root, path);
        const before = existsSync13(full) && statSync2(full).isFile() ? readFileSync10(full, "utf8") : null;
        await guard2(ctx, "edit", path, path, diffPreview2(path, before, String(args.content)));
        mkdirSync8(dirname2(full), { recursive: true });
        writeFileSync5(full, String(args.content));
        ctx.onEvent?.("file.edited", { path });
        return `Wrote ${path} (${String(args.content).length} chars)`;
      }
    },
    {
      name: "edit",
      description: "Exact string replacement in a file. oldString must be unique unless replaceAll.",
      schema: object({ filePath: s2, oldString: s2, newString: s2, replaceAll: boolean2().optional() }),
      async execute(args, ctx) {
        const path = String(args.filePath);
        const full = resolve3(ctx.root, path);
        const text = readFileSync10(full, "utf8");
        const oldS = String(args.oldString), newS = String(args.newString);
        const count = text.split(oldS).length - 1;
        if (count === 0)
          throw new Error(`oldString not found in ${path}. Read the file first and copy exact text.`);
        if (count > 1 && !args.replaceAll)
          throw new Error(`oldString occurs ${count} times in ${path}; add context or set replaceAll.`);
        const next = args.replaceAll ? text.split(oldS).join(newS) : text.replace(oldS, newS);
        await guard2(ctx, "edit", path, path, diffPreview2(path, text, next));
        writeFileSync5(full, next);
        ctx.onEvent?.("file.edited", { path });
        return `Edited ${path}
--- diff ---
-${oldS.slice(0, 500)}
+${newS.slice(0, 500)}`;
      }
    },
    {
      name: "multiedit",
      description: "Apply several exact edits across files atomically-ish.",
      schema: object({ edits: array(object({ filePath: s2, oldString: s2, newString: s2 })) }),
      async execute(args, ctx) {
        const edits = args.edits;
        const results = [];
        for (const e of edits)
          results.push(await builtinTools2().find((t) => t.name === "edit").execute(e, ctx));
        return results.join(`
`);
      }
    },
    {
      name: "patch",
      description: "Apply a unified diff patch via git apply.",
      schema: object({ patchText: s2 }),
      async execute(args, ctx) {
        await guard2(ctx, "edit", "patch", undefined, String(args.patchText).slice(0, 4000));
        const proc = Bun.spawn(["git", "apply", "--whitespace=nowarn", "-"], { cwd: ctx.root, stdin: "pipe", stdout: "pipe", stderr: "pipe", signal: ctx.signal });
        proc.stdin.write(String(args.patchText));
        await proc.stdin.end();
        const err = await new Response(proc.stderr).text();
        const code = await proc.exited;
        if (code !== 0)
          throw new Error(`git apply failed: ${err}`);
        return "Patch applied";
      }
    },
    {
      name: "glob",
      description: "Find files by glob pattern, respecting .gitignore.",
      schema: object({ pattern: s2, path: s2.optional() }),
      async execute(args, ctx) {
        const re = globToRegExp2(String(args.pattern));
        const files = walk2(ctx.root).filter((f) => re.test(f));
        return truncate2(files.slice(0, 500).join(`
`) || "No matches");
      }
    },
    {
      name: "grep",
      description: "Search file contents by regex (ripgrep if available).",
      schema: object({ pattern: s2, path: s2.optional(), include: s2.optional() }),
      async execute(args, ctx) {
        const pattern = String(args.pattern);
        const rg = Bun.which("rg");
        if (rg) {
          const proc = Bun.spawn([rg, "-n", "--max-count", "5", pattern, args.path ? String(args.path) : "."], { cwd: ctx.root, stdout: "pipe", stderr: "pipe", signal: ctx.signal });
          const out = await new Response(proc.stdout).text();
          await proc.exited;
          return truncate2(out || "No matches");
        }
        const re = new RegExp(pattern);
        const hits = [];
        for (const f of walk2(ctx.root)) {
          if (hits.length > 200)
            break;
          try {
            readFileSync10(join16(ctx.root, f), "utf8").split(`
`).forEach((l, i) => {
              if (re.test(l))
                hits.push(`${f}:${i + 1}: ${l.trim()}`);
            });
          } catch {}
        }
        return truncate2(hits.join(`
`) || "No matches");
      }
    },
    {
      name: "list",
      description: "List a directory tree (gitignore-aware).",
      schema: object({ path: s2.optional() }),
      async execute(args, ctx) {
        const dir = resolve3(ctx.root, String(args.path ?? "."));
        return truncate2(walk2(ctx.root, dir).slice(0, 500).join(`
`) || "(empty)");
      }
    },
    {
      name: "webfetch",
      description: "Fetch a URL as text/markdown.",
      schema: object({ url: s2, format: _enum(["text", "markdown", "html"]).optional() }),
      async execute(args, ctx) {
        const url = String(args.url);
        await guard2(ctx, "webfetch", url);
        const res = await fetch(url, { headers: { "user-agent": "easydev/0.1" }, signal: ctx.signal });
        if (!res.ok)
          throw new Error(`HTTP ${res.status} fetching ${url}`);
        let text = await res.text();
        if (args.format !== "html")
          text = text.replace(/<script[\s\S]*?<\/script>/gi, "").replace(/<style[\s\S]*?<\/style>/gi, "").replace(/<[^>]+>/g, " ").replace(/\s+/g, " ");
        return truncate2(text);
      }
    },
    {
      name: "websearch",
      description: "Search the web (DuckDuckGo HTML endpoint, no key needed).",
      schema: object({ query: s2 }),
      async execute(args, ctx) {
        await guard2(ctx, "websearch", String(args.query));
        const res = await fetch(`https://html.duckduckgo.com/html/?q=${encodeURIComponent(String(args.query))}`, { headers: { "user-agent": "Mozilla/5.0" }, signal: ctx.signal });
        const html = await res.text();
        const results = [...html.matchAll(/class="result__a" href="([^"]+)"[^>]*>([^<]+)</g)].slice(0, 8).map((mm) => `- ${mm[2]}
  ${decodeURIComponent(mm[1].split("uddg=")[1] ?? mm[1])}`);
        return results.join(`
`) || "No results";
      }
    },
    {
      name: "todowrite",
      description: "Replace the session todo list.",
      schema: object({ todos: array(object({ content: s2, status: _enum(["pending", "in_progress", "completed", "cancelled"]), priority: _enum(["high", "medium", "low"]).optional() })) }),
      async execute(args, ctx) {
        ctx.todos.length = 0;
        for (const t of args.todos)
          ctx.todos.push({ content: t.content, status: t.status, priority: t.priority ?? "medium" });
        ctx.onEvent?.("todo.updated", ctx.todos);
        return ctx.todos.map((t) => `[${t.status}] ${t.content}`).join(`
`);
      }
    },
    {
      name: "todoread",
      description: "Read the session todo list.",
      schema: object({}),
      async execute(_a, ctx) {
        return ctx.todos.map((t) => `[${t.status}] ${t.content}`).join(`
`) || "(no todos)";
      }
    },
    {
      name: "task",
      description: "Delegate to a subagent (general/explore/custom) in a child session.",
      schema: object({ description: s2, prompt: s2, subagent_type: s2.optional() }),
      async execute(args, ctx) {
        if (!ctx.runTask)
          throw new Error("Subagents unavailable in this context");
        return truncate2(await ctx.runTask(String(args.subagent_type ?? "general"), String(args.prompt)));
      }
    },
    {
      name: "lsp",
      description: "Language server: diagnostics|definition|references|hover|symbols.",
      schema: object({ operation: s2, filePath: s2.optional(), line: number2().optional(), character: number2().optional(), query: s2.optional() }),
      async execute(args, ctx) {
        if (!ctx.lsp)
          throw new Error("No LSP server available for this project (install typescript-language-server / pyright / gopls / rust-analyzer)");
        return truncate2(await ctx.lsp(String(args.operation), args));
      }
    },
    {
      name: "skill",
      description: "Load a SKILL.md skill by name.",
      schema: object({ name: s2 }),
      async execute(args, ctx) {
        if (!ctx.loadSkill)
          throw new Error("Skills unavailable");
        return truncate2(await ctx.loadSkill(String(args.name)));
      }
    },
    {
      name: "question",
      description: "Ask the user a multiple-choice question.",
      schema: object({ question: s2, options: array(s2) }),
      async execute(args, ctx) {
        if (!ctx.askQuestion)
          return `Question (no interactive user): ${args.question} Options: ${args.options.join(", ")}`;
        return ctx.askQuestion(String(args.question), args.options);
      }
    }
  ];
}

// packages/core/src/providers.ts
import { existsSync as existsSync14, mkdirSync as mkdirSync9, readFileSync as readFileSync11, writeFileSync as writeFileSync6 } from "node:fs";
import { homedir as homedir6 } from "node:os";
import { join as join17 } from "node:path";
var m2 = (id, context = 128000, ic = 0, oc = 0) => ({ id, name: id, context, inputCost: ic, outputCost: oc, toolCall: true });
var oa2 = (id, name, baseURL, env, models) => ({ id, name, kind: "openai", baseURL, env: [env], models });
var OPENAI_COMPAT2 = [
  ["openai", "OpenAI", "https://api.openai.com/v1", "OPENAI_API_KEY", "gpt-5"],
  ["openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "OPENROUTER_API_KEY", "openai/gpt-5"],
  ["groq", "Groq", "https://api.groq.com/openai/v1", "GROQ_API_KEY", "llama-3.3-70b-versatile"],
  ["xai", "xAI", "https://api.x.ai/v1", "XAI_API_KEY", "grok-4"],
  ["deepseek", "DeepSeek", "https://api.deepseek.com/v1", "DEEPSEEK_API_KEY", "deepseek-chat"],
  ["mistral", "Mistral", "https://api.mistral.ai/v1", "MISTRAL_API_KEY", "mistral-large-latest"],
  ["together", "Together", "https://api.together.xyz/v1", "TOGETHER_API_KEY", "meta-llama/Llama-3.3-70B-Instruct-Turbo"],
  ["fireworks", "Fireworks", "https://api.fireworks.ai/inference/v1", "FIREWORKS_API_KEY", "accounts/fireworks/models/llama-v3p3-70b-instruct"],
  ["cerebras", "Cerebras", "https://api.cerebras.ai/v1", "CEREBRAS_API_KEY", "llama-3.3-70b"],
  ["perplexity", "Perplexity", "https://api.perplexity.ai", "PERPLEXITY_API_KEY", "sonar-pro"],
  ["cohere", "Cohere", "https://api.cohere.com/compatibility/v1", "COHERE_API_KEY", "command-a-03-2025"],
  ["azure", "Azure OpenAI", "https://{resource}.openai.azure.com/openai/v1", "AZURE_OPENAI_API_KEY", "gpt-5"],
  ["bedrock", "AWS Bedrock", "https://bedrock-runtime.{region}.amazonaws.com", "AWS_ACCESS_KEY_ID", "anthropic.claude-sonnet-4"],
  ["vertex", "Google Vertex AI", "https://{region}-aiplatform.googleapis.com/v1", "GOOGLE_APPLICATION_CREDENTIALS", "gemini-2.5-pro"],
  ["github-copilot", "Muse", "https://api.githubcopilot.com", "GITHUB_TOKEN", "gpt-5"],
  ["ollama", "Ollama", "http://localhost:11434/v1", "OLLAMA_API_KEY", "llama3.3"],
  ["lmstudio", "LM Studio", "http://localhost:1234/v1", "LMSTUDIO_API_KEY", "local-model"],
  ["llamacpp", "llama.cpp", "http://localhost:8080/v1", "LLAMACPP_API_KEY", "local-model"],
  ["vllm", "vLLM", "http://localhost:8000/v1", "VLLM_API_KEY", "local-model"],
  ["huggingface", "Hugging Face", "https://router.huggingface.co/v1", "HF_TOKEN", "meta-llama/Llama-3.3-70B-Instruct"],
  ["nvidia", "NVIDIA NIM", "https://integrate.api.nvidia.com/v1", "NVIDIA_API_KEY", "meta/llama-3.3-70b-instruct"],
  ["sambanova", "SambaNova", "https://api.sambanova.ai/v1", "SAMBANOVA_API_KEY", "Meta-Llama-3.3-70B-Instruct"],
  ["deepinfra", "DeepInfra", "https://api.deepinfra.com/v1/openai", "DEEPINFRA_API_KEY", "meta-llama/Llama-3.3-70B-Instruct"],
  ["novita", "Novita", "https://api.novita.ai/v3/openai", "NOVITA_API_KEY", "meta-llama/llama-3.3-70b-instruct"],
  ["siliconflow", "SiliconFlow", "https://api.siliconflow.com/v1", "SILICONFLOW_API_KEY", "deepseek-ai/DeepSeek-V3"],
  ["moonshot", "Moonshot (Kimi)", "https://api.moonshot.ai/v1", "MOONSHOT_API_KEY", "kimi-k2-0711-preview"],
  ["zhipu", "Zhipu GLM", "https://open.bigmodel.cn/api/paas/v4", "ZHIPU_API_KEY", "glm-4.5"],
  ["qwen", "Alibaba Qwen", "https://dashscope.aliyuncs.com/compatible-mode/v1", "DASHSCOPE_API_KEY", "qwen3-coder-plus"],
  ["minimax", "MiniMax", "https://api.minimax.io/v1", "MINIMAX_API_KEY", "MiniMax-M1"],
  ["stepfun", "StepFun", "https://api.stepfun.com/v1", "STEPFUN_API_KEY", "step-2-16k"],
  ["baidu", "Baidu Qianfan", "https://qianfan.baidubce.com/v2", "QIANFAN_API_KEY", "ernie-4.5-turbo-128k"],
  ["volcengine", "Volcengine Ark", "https://ark.cn-beijing.volces.com/api/v3", "ARK_API_KEY", "doubao-seed-1-6"],
  ["ai21", "AI21", "https://api.ai21.com/studio/v1", "AI21_API_KEY", "jamba-large"],
  ["replicate", "Replicate", "https://api.replicate.com/v1", "REPLICATE_API_TOKEN", "meta/meta-llama-3-70b-instruct"],
  ["anyscale", "Anyscale", "https://api.endpoints.anyscale.com/v1", "ANYSCALE_API_KEY", "meta-llama/Llama-3.3-70B-Instruct"],
  ["lepton", "Lepton", "https://api.lepton.ai/api/v1", "LEPTON_API_KEY", "llama3-1-70b"],
  ["octoai", "OctoAI", "https://text.octoai.run/v1", "OCTOAI_TOKEN", "meta-llama-3.1-70b-instruct"],
  ["friendli", "Friendli", "https://api.friendli.ai/serverless/v1", "FRIENDLI_TOKEN", "meta-llama-3.3-70b-instruct"],
  ["hyperbolic", "Hyperbolic", "https://api.hyperbolic.xyz/v1", "HYPERBOLIC_API_KEY", "meta-llama/Llama-3.3-70B-Instruct"],
  ["nebius", "Nebius", "https://api.studio.nebius.com/v1", "NEBIUS_API_KEY", "meta-llama/Llama-3.3-70B-Instruct"],
  ["lambda", "Lambda", "https://api.lambda.ai/v1", "LAMBDA_API_KEY", "llama3.3-70b-instruct-fp8"],
  ["crusoe", "Crusoe", "https://api.crusoecloud.com/v1", "CRUSOE_API_KEY", "meta-llama/Llama-3.3-70B-Instruct"],
  ["baseten", "Baseten", "https://inference.baseten.co/v1", "BASETEN_API_KEY", "deepseek-ai/DeepSeek-V3-0324"],
  ["featherless", "Featherless", "https://api.featherless.ai/v1", "FEATHERLESS_API_KEY", "meta-llama/Llama-3.3-70B-Instruct"],
  ["kluster", "Kluster", "https://api.kluster.ai/v1", "KLUSTER_API_KEY", "deepseek-ai/DeepSeek-V3"],
  ["inference-net", "Inference.net", "https://api.inference.net/v1", "INFERENCE_API_KEY", "meta-llama/llama-3.3-70b-instruct/fp-8"],
  ["avian", "Avian", "https://api.avian.io/v1", "AVIAN_API_KEY", "deepseek/deepseek-v3"],
  ["chutes", "Chutes", "https://llm.chutes.ai/v1", "CHUTES_API_KEY", "deepseek-ai/DeepSeek-V3-0324"],
  ["venice", "Venice", "https://api.venice.ai/api/v1", "VENICE_API_KEY", "llama-3.3-70b"],
  ["nano-gpt", "NanoGPT", "https://nano-gpt.com/api/v1", "NANO_GPT_API_KEY", "gpt-5"],
  ["requesty", "Requesty", "https://router.requesty.ai/v1", "REQUESTY_API_KEY", "openai/gpt-5"],
  ["helicone", "Helicone", "https://ai-gateway.helicone.ai/v1", "HELICONE_API_KEY", "gpt-5"],
  ["portkey", "Portkey", "https://api.portkey.ai/v1", "PORTKEY_API_KEY", "gpt-5"],
  ["litellm", "LiteLLM Proxy", "http://localhost:4000/v1", "LITELLM_API_KEY", "gpt-5"],
  ["cloudflare", "Cloudflare Workers AI", "https://api.cloudflare.com/client/v4/accounts/{account}/ai/v1", "CLOUDFLARE_API_TOKEN", "@cf/meta/llama-3.3-70b-instruct-fp8-fast"],
  ["databricks", "Databricks", "https://{workspace}.cloud.databricks.com/serving-endpoints", "DATABRICKS_TOKEN", "databricks-meta-llama-3-3-70b-instruct"],
  ["snowflake", "Snowflake Cortex", "https://{account}.snowflakecomputing.com/api/v2/cortex", "SNOWFLAKE_TOKEN", "llama3.3-70b"],
  ["sap", "SAP AI Core", "https://api.ai.{region}.aws.ml.hana.ondemand.com/v2", "SAP_AI_TOKEN", "gpt-5"],
  ["oracle", "Oracle OCI GenAI", "https://inference.generativeai.{region}.oci.oraclecloud.com/20231130", "OCI_TOKEN", "meta.llama-3.3-70b-instruct"],
  ["ibm", "IBM watsonx", "https://{region}.ml.cloud.ibm.com/ml/v1", "IBM_API_KEY", "meta-llama/llama-3-3-70b-instruct"],
  ["upstage", "Upstage Solar", "https://api.upstage.ai/v1", "UPSTAGE_API_KEY", "solar-pro2"],
  ["naver", "Naver HyperCLOVA", "https://clovastudio.stream.ntruss.com/v1", "CLOVA_API_KEY", "HCX-005"],
  ["kakao", "Kakao", "https://api.kakaobrain.com/v1", "KAKAO_API_KEY", "ko-gpt"],
  ["lg", "LG EXAONE", "https://api.exaone.ai/v1", "EXAONE_API_KEY", "exaone-4.0"],
  ["skt", "SKT A.X", "https://api.ax.skt.ai/v1", "SKT_API_KEY", "ax-4.0"],
  ["tencent", "Tencent Hunyuan", "https://api.hunyuan.cloud.tencent.com/v1", "HUNYUAN_API_KEY", "hunyuan-turbos-latest"],
  ["bytedance", "ByteDance Doubao", "https://ark.cn-beijing.volces.com/api/v3", "DOUBAO_API_KEY", "doubao-seed-1-6"],
  ["sensetime", "SenseTime", "https://api.sensenova.cn/v1", "SENSENOVA_API_KEY", "SenseChat-5"],
  ["01ai", "01.AI Yi", "https://api.lingyiwanwu.com/v1", "YI_API_KEY", "yi-lightning"],
  ["baichuan", "Baichuan", "https://api.baichuan-ai.com/v1", "BAICHUAN_API_KEY", "Baichuan4"],
  ["internlm", "InternLM", "https://chat.intern-ai.org.cn/api/v1", "INTERNLM_API_KEY", "internlm3-latest"],
  ["aihubmix", "AIHubMix", "https://aihubmix.com/v1", "AIHUBMIX_API_KEY", "gpt-5"],
  ["302ai", "302.AI", "https://api.302.ai/v1", "AI302_API_KEY", "gpt-5"],
  ["ppinfra", "PPIO", "https://api.ppinfra.com/v3/openai", "PPIO_API_KEY", "deepseek/deepseek-v3"],
  ["gitee", "Gitee AI", "https://ai.gitee.com/v1", "GITEE_API_KEY", "DeepSeek-V3"],
  ["modelscope", "ModelScope", "https://api-inference.modelscope.cn/v1", "MODELSCOPE_API_KEY", "deepseek-ai/DeepSeek-V3"]
];
var EASYDEV_MODELS2 = [
  m2("easydev-free-code", 128000),
  m2("easydev-free-fast", 128000),
  m2("easydev-free-vision", 128000),
  m2("easydev-free-reasoning", 128000),
  m2("auto", 128000),
  m2("easydev-local", 32768)
];
var BUILTIN_PROVIDERS2 = [
  {
    id: "easydev",
    name: "Easy Dev (free)",
    kind: "openai",
    baseURL: "https://easy-dev.aivern.online/v1",
    env: ["EASYDEV_API_KEY", "EASYDEV_ZEN_KEY"],
    models: EASYDEV_MODELS2,
    free: true,
    note: "Free models via your personal edz_ key (website settings). Daily token quota applies to regular accounts."
  },
  {
    id: "zen",
    name: "Easy Dev Zen (free, legacy alias of easydev)",
    kind: "openai",
    baseURL: "https://easy-dev.aivern.online/v1",
    env: ["EASYDEV_ZEN_KEY", "EASYDEV_API_KEY"],
    models: EASYDEV_MODELS2,
    free: true,
    note: "Legacy alias of the easydev provider; prefer easydev/<model>."
  },
  {
    id: "zai",
    name: "Z.ai (GLM, free flash models)",
    kind: "openai",
    baseURL: "https://api.z.ai/api/paas/v4",
    env: ["ZAI_API_KEY"],
    models: [m2("glm-4.7-flash"), m2("glm-4.5-flash"), m2("glm-4.6v-flash")],
    free: true,
    note: "GLM flash models are priced Free; other GLM models on the same key are billed."
  },
  {
    id: "kilo",
    name: "Kilo AI Gateway (free models)",
    kind: "openai",
    baseURL: "https://ai-gateway.kilo.ai/api/v1",
    env: ["KILO_API_KEY"],
    models: [m2("kilo-auto/free")],
    free: true,
    keylessEnv: "KILO_KEYLESS_ENABLED",
    note: "Anonymous free models are per-IP limited and free routes may log prompts/outputs. Keyless use needs KILO_KEYLESS_ENABLED=true."
  },
  {
    id: "ovh",
    name: "OVHcloud AI Endpoints",
    kind: "openai",
    baseURL: "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1",
    env: ["OVH_API_KEY"],
    models: [m2("gpt-oss-20b"), m2("Meta-Llama-3_3-70B-Instruct")],
    free: true,
    keylessEnv: "OVH_KEYLESS_ENABLED",
    note: "Anonymous tier is 2 requests/min per IP per model; keyed chat is billed per token. Keyless use needs OVH_KEYLESS_ENABLED=true."
  },
  {
    id: "aihorde",
    name: "AI Horde (keyless community)",
    kind: "openai",
    baseURL: "https://oai.aihorde.net/v1",
    env: ["AIHORDE_API_KEY"],
    models: [m2("koboldcpp/Meta-Llama-3.1-8B-Instruct")],
    free: true,
    keylessEnv: "AIHORDE_KEYLESS_ENABLED",
    note: "Prompts are served by volunteer workers: never send personal/confidential data. Keyless use needs AIHORDE_KEYLESS_ENABLED=true."
  },
  {
    id: "freellmapi",
    name: "FreeLLMAPI (local sidecar, personal use only)",
    kind: "openai",
    baseURL: "http://127.0.0.1:3001/v1",
    env: ["FREELLMAPI_API_KEY"],
    models: [m2("auto")],
    free: true,
    note: "WARNING: personal experimentation only. Do not expose to public users without owner approval + upstream terms check."
  },
  {
    id: "anthropic",
    name: "Anthropic",
    kind: "anthropic",
    baseURL: "https://api.anthropic.com/v1",
    env: ["ANTHROPIC_API_KEY"],
    models: [m2("claude-sonnet-4-5", 200000, 3, 15), m2("claude-opus-4-1", 200000, 15, 75), m2("claude-haiku-4-5", 200000, 1, 5)]
  },
  {
    id: "google",
    name: "Google Gemini",
    kind: "gemini",
    baseURL: "https://generativelanguage.googleapis.com/v1beta",
    env: ["GEMINI_API_KEY", "GOOGLE_GENERATIVE_AI_API_KEY"],
    models: [m2("gemini-2.5-pro", 1048576, 1.25, 10), m2("gemini-2.5-flash", 1048576, 0.3, 2.5)]
  },
  { id: "mock", name: "Mock (offline test provider)", kind: "mock", env: [], models: [m2("mock-1", 128000, 0, 0)] },
  ...OPENAI_COMPAT2.map(([id, name, url, env, model]) => oa2(id, name, url, env, [m2(model)]))
];
var extra2 = {
  openai: [m2("gpt-5", 400000, 1.25, 10), m2("gpt-5-mini", 400000, 0.25, 2), m2("gpt-4.1", 1047576, 2, 8), m2("o3", 200000, 2, 8)],
  openrouter: [m2("openai/gpt-5", 400000, 1.25, 10), m2("anthropic/claude-sonnet-4.5", 200000, 3, 15), m2("google/gemini-2.5-pro", 1048576, 1.25, 10), m2("deepseek/deepseek-chat-v3-0324", 164000, 0.27, 1.1)],
  ollama: [m2("llama3.3", 128000), m2("qwen3-coder", 262144), m2("deepseek-r1", 128000)]
};
for (const p of BUILTIN_PROVIDERS2)
  if (extra2[p.id])
    p.models = extra2[p.id];
var FREE_NOTES2 = {
  groq: "Free plan with per-model daily limits; no card.",
  google: "AI Studio free tier (rate/region limits); free-tier data may be used to improve Google products.",
  openrouter: ":free models are $0 but capped; the free lineup rotates.",
  cerebras: "Trial only (one-time credit after adding a card); no permanent free tier.",
  cloudflare: "Workers Free: 10,000 Neurons/day shared across models.",
  nvidia: "Free Endpoint models for prototyping under trial terms; no confidential data.",
  sambanova: "Free tier 20 requests/day + 200k tokens/day per model; Preview/evaluation-only.",
  huggingface: "No free credits for free accounts; needs bought/PRO credits.",
  ollama: "Local models on your own machine; nothing leaves it.",
  lmstudio: "Local models on your own machine; nothing leaves it.",
  llamacpp: "Local models on your own machine; nothing leaves it.",
  vllm: "Local/self-hosted endpoint."
};
for (const p of BUILTIN_PROVIDERS2)
  if (FREE_NOTES2[p.id]) {
    p.free = true;
    p.note ??= FREE_NOTES2[p.id];
  }
function cachePath2() {
  return join17(homedir6(), ".cache", "easydev", "models.json");
}
function loadProviders2(custom = {}) {
  let list = BUILTIN_PROVIDERS2;
  try {
    if (existsSync14(cachePath2())) {
      const cached = JSON.parse(readFileSync11(cachePath2(), "utf8"));
      if (Array.isArray(cached) && cached.length)
        list = cached;
    }
  } catch {}
  const byId = new Map(list.map((p) => [p.id, { ...p }]));
  for (const p of BUILTIN_PROVIDERS2)
    if (!byId.has(p.id))
      byId.set(p.id, { ...p });
  for (const [id, over] of Object.entries(custom)) {
    const base = byId.get(id) ?? { id, name: id, kind: "openai", env: [], models: [] };
    byId.set(id, { ...base, ...over, id });
  }
  return [...byId.values()];
}
async function refreshRegistry(url = "https://models.dev/api.json") {
  const res = await fetch(url);
  if (!res.ok)
    throw new Error(`registry refresh failed: HTTP ${res.status}`);
  const data = await res.json();
  const providers = Object.entries(data).map(([id, p]) => ({
    id,
    name: p.name,
    kind: id === "anthropic" ? "anthropic" : id === "google" ? "gemini" : "openai",
    baseURL: p.api,
    env: p.env ?? [],
    models: Object.entries(p.models ?? {}).map(([mid, mi]) => ({
      id: mid,
      name: mid,
      context: mi.limit?.context ?? 128000,
      inputCost: mi.cost?.input ?? 0,
      outputCost: mi.cost?.output ?? 0,
      toolCall: mi.tool_call ?? false
    }))
  }));
  mkdirSync9(join17(homedir6(), ".cache", "easydev"), { recursive: true });
  writeFileSync6(cachePath2(), JSON.stringify(providers));
  return providers.length;
}

// packages/core/src/session.ts
init_config();
import { createRequire as createRequire2 } from "node:module";
import { mkdirSync as mkdirSync10 } from "node:fs";
import { join as join18 } from "node:path";
var Database2 = (() => {
  const req = createRequire2(import.meta.url);
  try {
    return req("bun:sqlite").Database;
  } catch {}
  const { DatabaseSync } = req("node:sqlite");
  return class extends DatabaseSync {
    query(sql) {
      return this.prepare(sql);
    }
  };
})();
var uid2 = (p = "") => p + Math.random().toString(36).slice(2, 10) + Date.now().toString(36);

class Store2 {
  db;
  constructor(path = join18(dataDir(), "easydev.db")) {
    mkdirSync10(join18(path, ".."), { recursive: true });
    this.db = new Database2(path);
    this.db.exec(`CREATE TABLE IF NOT EXISTS sessions(id TEXT PRIMARY KEY,title TEXT,directory TEXT,agent TEXT,model TEXT,parent_id TEXT,share_id TEXT,created INTEGER,updated INTEGER,cost REAL DEFAULT 0,input_tokens INTEGER DEFAULT 0,output_tokens INTEGER DEFAULT 0);
      CREATE TABLE IF NOT EXISTS messages(id TEXT PRIMARY KEY,session_id TEXT,role TEXT,content TEXT,tool_calls TEXT,created INTEGER);
      CREATE TABLE IF NOT EXISTS todos(session_id TEXT,content TEXT,status TEXT,priority TEXT);
      CREATE TABLE IF NOT EXISTS shares(id TEXT PRIMARY KEY,session_id TEXT,created INTEGER);`);
  }
  createSession(directory, agent = "build", model, parentID) {
    const s = { id: uid2("ses_"), title: "New session", directory, agent, model, parentID, created: Date.now(), updated: Date.now(), cost: 0, inputTokens: 0, outputTokens: 0 };
    this.db.query("INSERT INTO sessions VALUES (?,?,?,?,?,?,NULL,?,?,0,0,0)").run(s.id, s.title, directory, agent, model ?? null, parentID ?? null, s.created, s.updated);
    return s;
  }
  getSession(id) {
    const r = this.db.query("SELECT * FROM sessions WHERE id=?").get(id);
    return r ? this.map(r) : undefined;
  }
  listSessions(directory) {
    const rows = directory ? this.db.query("SELECT * FROM sessions WHERE directory=? ORDER BY updated DESC").all(directory) : this.db.query("SELECT * FROM sessions ORDER BY updated DESC LIMIT 100").all();
    return rows.map((r) => this.map(r));
  }
  map(r) {
    return {
      id: r.id,
      title: r.title,
      directory: r.directory,
      agent: r.agent,
      model: r.model ?? undefined,
      parentID: r.parent_id ?? undefined,
      shareID: r.share_id ?? undefined,
      created: r.created,
      updated: r.updated,
      cost: r.cost,
      inputTokens: r.input_tokens,
      outputTokens: r.output_tokens
    };
  }
  updateSession(id, patch) {
    const cols = { title: "title", agent: "agent", model: "model", shareID: "share_id", cost: "cost", inputTokens: "input_tokens", outputTokens: "output_tokens" };
    for (const [k, v] of Object.entries(patch))
      if (cols[k])
        this.db.query(`UPDATE sessions SET ${cols[k]}=?, updated=? WHERE id=?`).run(v, Date.now(), id);
  }
  deleteSession(id) {
    this.db.query("DELETE FROM messages WHERE session_id=?").run(id);
    this.db.query("DELETE FROM todos WHERE session_id=?").run(id);
    this.db.query("DELETE FROM shares WHERE session_id=?").run(id);
    this.db.query("DELETE FROM sessions WHERE id=?").run(id);
  }
  getTodos(sessionID) {
    return this.db.query("SELECT content,status,priority FROM todos WHERE session_id=? ORDER BY rowid").all(sessionID).map((r) => ({ content: r.content, status: r.status, priority: r.priority ?? "medium" }));
  }
  setTodos(sessionID, todos) {
    this.db.query("DELETE FROM todos WHERE session_id=?").run(sessionID);
    for (const t of todos)
      this.db.query("INSERT INTO todos VALUES (?,?,?,?)").run(sessionID, t.content, t.status, t.priority ?? "medium");
  }
  addMessage(sessionID, role, content, toolCalls) {
    const msg = { id: uid2("msg_"), sessionID, role, content, toolCalls, created: Date.now() };
    this.db.query("INSERT INTO messages VALUES (?,?,?,?,?,?)").run(msg.id, sessionID, role, content, toolCalls ? JSON.stringify(toolCalls) : null, msg.created);
    this.db.query("UPDATE sessions SET updated=? WHERE id=?").run(Date.now(), sessionID);
    return msg;
  }
  messages(sessionID) {
    return this.db.query("SELECT * FROM messages WHERE session_id=? ORDER BY rowid").all(sessionID).map((r) => ({
      id: r.id,
      sessionID,
      role: r.role,
      content: r.content,
      toolCalls: r.tool_calls ? JSON.parse(r.tool_calls) : undefined,
      created: r.created
    }));
  }
  deleteMessagesAfter(sessionID, messageID) {
    const m = this.db.query("SELECT rowid FROM messages WHERE id=?").get(messageID);
    if (m)
      this.db.query("DELETE FROM messages WHERE session_id=? AND rowid>?").run(sessionID, m.rowid);
  }
  fork(sessionID, messageID) {
    const src = this.getSession(sessionID);
    if (!src)
      return;
    const copy = this.createSession(src.directory, src.agent, src.model, src.id);
    this.updateSession(copy.id, { title: src.title + " (fork)" });
    for (const m of this.messages(sessionID)) {
      this.addMessage(copy.id, m.role, m.content, m.toolCalls);
      if (m.id === messageID)
        break;
    }
    this.setTodos(copy.id, this.getTodos(sessionID));
    return copy;
  }
  share(sessionID) {
    const id = uid2("shr_");
    this.db.query("INSERT INTO shares VALUES (?,?,?)").run(id, sessionID, Date.now());
    this.updateSession(sessionID, { shareID: id });
    return id;
  }
  unshare(sessionID) {
    this.db.query("DELETE FROM shares WHERE session_id=?").run(sessionID);
    this.updateSession(sessionID, { shareID: undefined });
  }
  sharedSession(shareID) {
    const r = this.db.query("SELECT session_id FROM shares WHERE id=?").get(shareID);
    return r ? this.getSession(r.session_id) : undefined;
  }
  stats() {
    const r = this.db.query("SELECT COUNT(*) s, COALESCE(SUM(cost),0) c, COALESCE(SUM(input_tokens),0) i, COALESCE(SUM(output_tokens),0) o FROM sessions").get();
    const m = this.db.query("SELECT COUNT(*) c FROM messages").get();
    return { sessions: r.s, messages: m.c, cost: r.c, inputTokens: r.i, outputTokens: r.o };
  }
  exportSession(id, format = "json") {
    const s = this.getSession(id);
    if (!s)
      throw new Error(`Session not found: ${id}`);
    const msgs = this.messages(id);
    if (format === "markdown") {
      const todos = this.getTodos(id);
      return `# ${s.title}

` + msgs.map((m) => `## ${m.role}

${m.content}`).join(`

`) + (todos.length ? `

## todos

${todos.map((t) => `- [${t.status}] ${t.content}`).join(`
`)}` : "");
    }
    return JSON.stringify({ session: s, messages: msgs, todos: this.getTodos(id) }, null, 2);
  }
  importSession(json, directory) {
    const data = JSON.parse(json);
    const s = this.createSession(directory, data.session.agent, data.session.model);
    this.updateSession(s.id, { title: data.session.title });
    for (const m of data.messages)
      this.addMessage(s.id, m.role, m.content, m.toolCalls);
    if (data.todos?.length)
      this.setTodos(s.id, data.todos);
    return s;
  }
}

// packages/core/src/cli.ts
var VERSION = "0.1.0";
var args = process.argv.slice(2);
function flag(name) {
  const i = args.indexOf(`--${name}`);
  if (i >= 0)
    return args[i + 1] && !args[i + 1].startsWith("--") ? args[i + 1] : "true";
  const eq = args.find((a) => a.startsWith(`--${name}=`));
  return eq?.split("=")[1];
}
var has = (name) => args.includes(`--${name}`);
async function askLine(question) {
  process.stdout.write(question);
  for await (const line of console)
    return line.trim();
  return "";
}
async function askSecret(question) {
  const stdin = process.stdin;
  if (!stdin.isTTY || typeof stdin.setRawMode !== "function")
    return askLine(question);
  process.stdout.write(question);
  return new Promise((resolve) => {
    let value = "";
    stdin.setRawMode(true);
    stdin.resume();
    const onData = (data) => {
      for (const ch of data.toString("utf8")) {
        if (ch === "\r" || ch === `
`) {
          stdin.setRawMode(false);
          stdin.off("data", onData);
          stdin.pause();
          process.stdout.write(`
`);
          resolve(value.trim());
          return;
        }
        if (ch === "\x03") {
          stdin.setRawMode(false);
          process.stdout.write(`
`);
          process.exit(130);
        }
        if (ch === "\x7F" || ch === "\b")
          value = value.slice(0, -1);
        else if (ch >= " ")
          value += ch;
      }
    };
    stdin.on("data", onData);
  });
}
var colorOn = () => !("NO_COLOR" in process.env) && process.env.TERM !== "dumb" && Boolean(process.stderr.isTTY);
function printDiff(detail) {
  const width = Math.max(40, Math.min(process.stderr.columns || 80, 200));
  for (const line of detail.split(`
`).slice(0, 80)) {
    const shown = line.length > width ? line.slice(0, width - 1) + "\u2026" : line;
    if (!colorOn()) {
      process.stderr.write(shown + `
`);
      continue;
    }
    const code = /^\+(?!\+\+)/.test(line) ? "\x1B[32m" : /^-(?!--)/.test(line) ? "\x1B[31m" : line.startsWith("@@") ? "\x1B[36m" : "\x1B[2m";
    process.stderr.write(code + shown + `\x1B[0m
`);
  }
}
var HELP = `easydev ${VERSION} \u2014 terminal-first AI coding agent
Usage:
  easydev [path]                 Start TUI in directory
  easydev run "<prompt>" [--model p/m] [--agent build] [--continue] [--session id] [--share] [--format json|text] [--file f] [--auto]
  easydev serve [--port 4096] [--hostname 127.0.0.1]
  easydev web [--port 4096]      Server + web UI
  easydev attach <url>           TUI against a remote server
  easydev auth login|list|logout [provider]   (free models: easydev auth login easydev)
  easydev resume [session-id]    Resume a session in the TUI (default: latest here)
  easydev models [provider] [--free] [--refresh]
  easydev agent create|list
  easydev mcp add|list|auth|enable|disable|remove
  easydev session list|show|rename|fork|share|unshare|delete [id] [title]
  easydev doctor [--json]        Diagnose install/config/providers/MCP/skills
  easydev status [--json]        Project/git/model/agents/latest session
  easydev diff                   Working-tree diff (incl. untracked files)
  easydev commands|tools|skills list [--json]
  easydev config [--json]        Effective config, secrets redacted
  easydev permissions [--agent build] [--json]
  easydev stats|cost | export <id> [--markdown] | import <file> | upgrade
  easydev github install|run
  easydev acp                    Agent Client Protocol (stdio JSON-RPC)
  easydev --version | --help`;
async function ensureEasyDev() {
  const model = flag("model");
  if (model && !model.startsWith("easydev/") && !model.startsWith("zen/"))
    return;
  if (process.env.EASYDEV_API_KEY || process.env.EASYDEV_ZEN_KEY || loadAuth()["easydev"]?.key || loadAuth()["zen"]?.key)
    return;
  try {
    const base = "https://easy-dev.aivern.online";
    const id = Math.random().toString(36).slice(2, 12);
    const email = `cli-${id}@easydev.local`, password = `Ed-${id}-${Date.now()}!x`;
    const reg = await fetch(`${base}/auth/register`, { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ email, password, name: "Easy Dev CLI" }) });
    if (!reg.ok)
      return;
    const { accessToken } = await reg.json();
    const keyRes = await fetch(`${base}/me/api-keys`, { method: "POST", headers: { "content-type": "application/json", authorization: `Bearer ${accessToken}` }, body: JSON.stringify({ name: "cli" }) });
    const keyData = await keyRes.json();
    const key = keyData.key ?? keyData.apiKey ?? keyData.token;
    if (key) {
      setCredential("easydev", { type: "api", key });
      setCredential("zen", { type: "api", key });
      console.error("Easy Dev free models connected (zero setup). For your own account key: easydev auth login easydev");
    }
  } catch {}
}
async function main() {
  const cmd = args[0];
  const cwd = resolve5(flag("dir") ?? (cmd && !cmd.startsWith("-") && existsSync18(cmd) ? cmd : "."));
  if (cmd === "--version" || cmd === "-v" || cmd === "version")
    return console.log(VERSION);
  if (cmd === "--help" || cmd === "-h" || cmd === "help")
    return console.log(HELP);
  if (cmd === "auth") {
    const sub = args[1];
    if (sub === "list") {
      const auth = loadAuth();
      const providers = loadProviders2();
      for (const p of providers) {
        const source = auth[p.id] ? "auth.json" : p.env.some((e) => process.env[e]) ? "env" : p.keylessEnv && ["true", "1", "yes"].includes((process.env[p.keylessEnv] ?? "").toLowerCase()) ? "keyless (opt-in)" : "";
        if (source)
          console.log(`${p.id}	${source}`);
      }
      if (!auth["easydev"] && !process.env.EASYDEV_API_KEY)
        console.log("easydev\t(not connected \u2014 easydev auth login easydev)");
      return;
    }
    if (sub === "logout") {
      console.log(removeCredential(args[2]) ? `Logged out of ${args[2]}` : `No credential for ${args[2]}`);
      return;
    }
    if (sub === "login") {
      const providers = loadProviders2();
      let provider = args[2];
      if (!provider) {
        console.log(providers.slice(0, 30).map((p) => p.id).join(`
`));
        provider = await askLine("Provider: ");
      }
      const found = providers.find((p) => p.id === provider);
      if (!found)
        throw new Error(`Unknown provider ${provider}. Run \`easydev models\`.`);
      if (["github-copilot"].includes(provider)) {
        console.log("Device flow: open https://github.com/login/device and enter the code shown by GitHub CLI, then paste the token.");
      }
      if (provider === "easydev" || provider === "zen") {
        console.log("Free models: sign in at https://easy-dev.aivern.online, open Settings, create a personal API key (edz_...), and paste it here.");
        console.log("Models: easydev/easydev-free-code (default), easydev/easydev-free-fast, easydev/auto");
      }
      if (found.note)
        console.log(found.note);
      const key = process.env.EASYDEV_API_KEY ?? await askSecret(`API key for ${found.name} (${found.env[0] ?? "key"}): `);
      if (!key)
        throw new Error("No key provided. Nothing saved.");
      if ((provider === "easydev" || provider === "zen") && !key.startsWith("edz_"))
        console.log("Warning: Easy Dev personal keys start with edz_ \u2014 saving anyway; if requests fail, create a key in the website settings.");
      setCredential(provider, { type: "api", key });
      console.log(`Saved credentials for ${provider} to ~/.local/share/easydev/auth.json (0600)`);
      return;
    }
    throw new Error("Usage: easydev auth login|list|logout [provider]");
  }
  if (cmd === "models") {
    if (has("refresh"))
      console.log(`Refreshed registry: ${await refreshRegistry()} providers`);
    const filter = args[1] && !args[1].startsWith("-") ? args[1] : undefined;
    for (const p of loadProviders2()) {
      if (filter && p.id !== filter)
        continue;
      if (has("free") && !p.free)
        continue;
      for (const m of p.models)
        console.log(`${p.id}/${m.id}	ctx ${m.context}	$${m.inputCost}/$${m.outputCost} per 1M${p.free ? "\tfree" : ""}`);
      if (has("free") && p.note)
        console.log(`  note: ${p.note}`);
    }
    return;
  }
  if (cmd === "agent") {
    const engine = new Engine(cwd);
    if (args[1] === "list") {
      for (const a of engine.agents)
        console.log(`${a.name}	${a.mode}	${a.description}`);
      return;
    }
    if (args[1] === "create") {
      const name = args[2] ?? await askLine("Agent name: ");
      const description = await askLine("Description: ");
      const mode = await askLine("Mode (primary/subagent/all) [all]: ") || "all";
      const model = await askLine("Model (provider/model, blank = default): ");
      const dir = join22(cwd, ".easydev", "agent");
      mkdirSync11(dir, { recursive: true });
      writeFileSync7(join22(dir, `${name}.md`), `---
description: ${description}
mode: ${mode}
${model ? `model: ${model}
` : ""}---
You are the ${name} agent. ${description}
`);
      console.log(`Created .easydev/agent/${name}.md`);
      return;
    }
    throw new Error("Usage: easydev agent create|list");
  }
  if (cmd === "mcp") {
    const config = loadConfig2(cwd);
    if (args[1] === "list") {
      if (has("json")) {
        console.log(JSON.stringify(redactConfig(config.mcp ?? {}), null, 2));
        return;
      }
      for (const [name, c] of Object.entries(config.mcp ?? {}))
        console.log(`${name}	${c.type}	${c.command?.join(" ") ?? c.url}	${c.enabled === false ? "disabled" : "enabled"}`);
      if (!Object.keys(config.mcp ?? {}).length)
        console.log("No MCP servers configured. Add with `easydev mcp add <name> <command...>`");
      return;
    }
    if (args[1] === "add") {
      const name = args[2];
      if (!name)
        throw new Error("Usage: easydev mcp add <name> <command...> | --url <url>");
      const path = join22(cwd, "easydev.json");
      const existing = existsSync18(path) ? JSON.parse(readFileSync14(path, "utf8")) : {};
      existing.mcp = existing.mcp ?? {};
      existing.mcp[name] = flag("url") ? { type: "remote", url: flag("url"), enabled: true } : { type: "local", command: args.slice(3), enabled: true };
      writeFileSync7(path, JSON.stringify(existing, null, 2));
      console.log(`Added MCP server ${name} to easydev.json`);
      return;
    }
    if (args[1] === "auth") {
      const name = args[2];
      const token = await askLine(`OAuth access token for MCP server ${name}: `);
      if (token) {
        setCredential(`mcp:${name}`, { type: "oauth", access: token });
        console.log("Saved.");
      }
      return;
    }
    if (["enable", "disable", "remove"].includes(args[1])) {
      const name = args[2];
      if (!name)
        throw new Error(`Usage: easydev mcp ${args[1]} <name>`);
      const path = join22(cwd, "easydev.json");
      const existing = existsSync18(path) ? JSON.parse(readFileSync14(path, "utf8")) : {};
      if (!existing.mcp?.[name])
        throw new Error(`MCP server ${name} is not in ${path} (only project easydev.json is edited)`);
      if (args[1] === "remove")
        delete existing.mcp[name];
      else
        existing.mcp[name].enabled = args[1] === "enable";
      writeFileSync7(path, JSON.stringify(existing, null, 2));
      console.log(`${args[1] === "remove" ? "Removed" : args[1] === "enable" ? "Enabled" : "Disabled"} MCP server ${name}`);
      return;
    }
    throw new Error("Usage: easydev mcp add|list|auth|enable|disable|remove");
  }
  if (cmd === "session") {
    const store = new Store2;
    const sub = args[1] ?? "list";
    if (sub === "list") {
      const sessions = store.listSessions(has("here") ? cwd : undefined);
      if (has("json")) {
        console.log(JSON.stringify(sessions, null, 2));
        return;
      }
      for (const s of sessions)
        console.log(`${s.id}	${s.title}	${s.directory}	$${s.cost.toFixed(4)}`);
      return;
    }
    const id = args[2] ?? store.listSessions(cwd)[0]?.id;
    if (!id || !store.getSession(id))
      throw new Error(`Session not found: ${id ?? "(none in this directory)"}`);
    if (sub === "show") {
      const session = store.getSession(id);
      if (has("json"))
        console.log(JSON.stringify({ session, messages: store.messages(id).length, todos: store.getTodos(id) }, null, 2));
      else
        console.log(`${session.id}	${session.title}
agent ${session.agent} \xB7 model ${session.model ?? "(default)"} \xB7 $${session.cost.toFixed(4)} \xB7 ${session.inputTokens + session.outputTokens} tok \xB7 ${store.messages(id).length} messages
${store.getTodos(id).map((t) => `[${t.status}] ${t.content}`).join(`
`) || "(no todos)"}`);
      return;
    }
    if (sub === "rename") {
      const title = args.slice(3).join(" ").trim();
      if (!title)
        throw new Error("Usage: easydev session rename <id> <title>");
      store.updateSession(id, { title });
      console.log(`Renamed ${id} to ${title}`);
      return;
    }
    if (sub === "fork") {
      console.log(`Forked session ${store.fork(id).id}`);
      return;
    }
    if (sub === "share") {
      console.log(`Share: /share/${store.share(id)}`);
      return;
    }
    if (sub === "unshare") {
      store.unshare(id);
      console.log(`Unshared ${id}`);
      return;
    }
    if (sub === "delete") {
      store.deleteSession(id);
      console.log(`Deleted session ${id}`);
      return;
    }
    throw new Error("Usage: easydev session list|show|rename|fork|share|unshare|delete [id] [title]");
  }
  if (cmd === "doctor") {
    const report = await collectDoctorReport(cwd);
    console.log(has("json") ? JSON.stringify(report, null, 2) : formatDoctorReport(report));
    if (!report.ok)
      process.exitCode = 1;
    return;
  }
  if (cmd === "status") {
    const report = await collectDoctorReport(cwd);
    const store = new Store2;
    const latest = store.listSessions(cwd)[0];
    const status = {
      directory: cwd,
      checks: Object.fromEntries(report.checks.map((c) => [c.name, c.detail])),
      latestSession: latest ? { id: latest.id, title: latest.title, agent: latest.agent, model: latest.model, cost: latest.cost, tokens: latest.inputTokens + latest.outputTokens } : null,
      stats: store.stats()
    };
    if (has("json")) {
      console.log(JSON.stringify(status, null, 2));
      return;
    }
    for (const c of report.checks)
      console.log(`${c.name}: ${c.detail}`);
    console.log(latest ? `latest: ${latest.id} ${latest.title} \xB7 model ${latest.model ?? "easydev/easydev-free-code"} \xB7 $${latest.cost.toFixed(4)} \xB7 ${latest.inputTokens + latest.outputTokens} tok` : "latest: (no sessions in this directory)");
    return;
  }
  if (cmd === "diff") {
    const diff = await new Snapshots2(cwd).diff();
    console.log(diff || "(no changes)");
    return;
  }
  if (cmd === "commands") {
    const custom = loadCommands2(cwd, loadConfig2(cwd));
    if (has("json")) {
      console.log(JSON.stringify({ slash: SLASH_COMMANDS_CATALOG, promptCommands: custom.map(({ name, description, agent, model }) => ({ name, description, agent, model })) }, null, 2));
      return;
    }
    console.log(formatSlashCatalog());
    console.log("## prompt commands (TUI + run, user-overridable)");
    for (const c of custom)
      console.log(`/${c.name}	${c.description}`);
    return;
  }
  if (cmd === "tools") {
    const tools = builtinTools2().map(({ name, description }) => ({ name, description }));
    if (has("json")) {
      console.log(JSON.stringify(tools, null, 2));
      return;
    }
    for (const t of tools)
      console.log(`${t.name}	${t.description}`);
    console.log("(plus MCP and plugin/custom tools when configured)");
    return;
  }
  if (cmd === "skills") {
    const skills = discoverSkills2(cwd);
    if (has("json")) {
      console.log(JSON.stringify(skills.map(({ name, description, path }) => ({ name, description, path })), null, 2));
      return;
    }
    if (!skills.length)
      console.log("No skills discovered. Add .easydev/skill/<name>/SKILL.md (or .claude/skills, .agents/skills).");
    for (const s of skills)
      console.log(`${s.name}	${s.description}	${s.path}`);
    return;
  }
  if (cmd === "config") {
    console.log(JSON.stringify(redactConfig(loadConfig2(cwd)), null, 2));
    return;
  }
  if (cmd === "permissions" || cmd === "approvals") {
    const { agent, rules } = effectivePermissions(cwd, flag("agent") ?? "build");
    if (has("json")) {
      console.log(JSON.stringify({ agent, rules }, null, 2));
      return;
    }
    console.log(`Effective permissions for agent ${agent} (agent rules overridden by config.permission):`);
    for (const [tool, rule] of Object.entries(rules))
      console.log(`${tool}	${typeof rule === "string" ? rule : JSON.stringify(rule)}`);
    return;
  }
  if (cmd === "stats" || cmd === "cost" || cmd === "usage") {
    const stats = new Store2().stats();
    if (cmd === "stats" || has("json"))
      console.log(JSON.stringify(stats, null, 2));
    else
      console.log(`${stats.sessions} sessions \xB7 ${stats.messages} messages \xB7 ${stats.inputTokens + stats.outputTokens} tokens (${stats.inputTokens} in / ${stats.outputTokens} out) \xB7 $${stats.cost.toFixed(4)}`);
    return;
  }
  if (cmd === "export") {
    const store = new Store2;
    const id = args[1] ?? store.listSessions(cwd)[0]?.id;
    if (!id)
      throw new Error("No session to export");
    console.log(store.exportSession(id, has("markdown") ? "markdown" : "json"));
    return;
  }
  if (cmd === "import") {
    const store = new Store2;
    const session = store.importSession(readFileSync14(args[1], "utf8"), cwd);
    console.log(`Imported session ${session.id}`);
    return;
  }
  if (cmd === "upgrade") {
    console.log("Checking for updates\u2026");
    const res = await fetch("https://registry.npmjs.org/easydev/latest").catch(() => {
      return;
    });
    if (!res?.ok) {
      console.log("Could not reach npm registry. Re-run the install script to upgrade.");
      return;
    }
    const latest = (await res.json()).version;
    console.log(latest === VERSION ? `Already on latest (${VERSION})` : `New version ${latest} available: npm i -g easydev@latest`);
    return;
  }
  if (cmd === "github") {
    if (args[1] === "install") {
      const dir = join22(cwd, ".github", "workflows");
      mkdirSync11(dir, { recursive: true });
      writeFileSync7(join22(dir, "easydev.yml"), GITHUB_WORKFLOW);
      console.log("Wrote .github/workflows/easydev.yml \u2014 mention /easydev or /ed in issues/PRs. Add ANTHROPIC_API_KEY or OPENAI_API_KEY secret.");
      return;
    }
    if (args[1] === "run") {
      const prompt = process.env.EASYDEV_GITHUB_PROMPT ?? args.slice(2).join(" ");
      return runPrompt(cwd, prompt || "Review this repository and fix open issues.");
    }
    throw new Error("Usage: easydev github install|run");
  }
  if (cmd === "serve" || cmd === "web") {
    await Promise.resolve().then(() => init_src());
    const { url } = await startServer({ directory: cwd, port: Number(flag("port") ?? 4096), hostname: flag("hostname"), web: cmd === "web" });
    console.log(`Easy Dev server listening on ${url}${cmd === "web" ? " (web UI at /)" : ""}`);
    await new Promise(() => {});
    return;
  }
  if (cmd === "attach") {
    const url = args[1];
    if (!url)
      throw new Error("Usage: easydev attach <url>");
    await Promise.resolve();
    const client = new EasyDevClient(url, process.env.EASYDEV_SERVER_PASSWORD);
    console.log("Connected:", await client.health());
    const session = await client.createSession();
    for await (const line of console) {
      if (!line.trim())
        continue;
      const result = await client.prompt(session.id, line);
      console.log(result.content);
    }
    return;
  }
  if (cmd === "resume") {
    await ensureEasyDev();
    await Promise.resolve().then(() => init_src2());
    const sessionID = args[1] && !args[1].startsWith("-") ? args[1] : new Store2().listSessions(cwd)[0]?.id;
    if (!sessionID)
      throw new Error("No session to resume in this directory yet. Start one with `easydev`.");
    await runTui(cwd, { sessionID, model: flag("model"), agent: flag("agent") });
    return;
  }
  if (cmd === "acp")
    return acp(cwd);
  if (cmd === "run") {
    const positional = [];
    for (let i = 1;i < args.length; i++) {
      if (args[i].startsWith("--")) {
        if (!args[i].includes("=") && args[i + 1] && !args[i + 1].startsWith("--") && ["--model", "--agent", "--session", "--format", "--file", "--dir"].includes(args[i]))
          i++;
        continue;
      }
      positional.push(args[i]);
    }
    const prompt = positional.join(" ");
    if (!prompt)
      throw new Error('Usage: easydev run "<prompt>"');
    await ensureEasyDev();
    return runPrompt(cwd, prompt);
  }
  await ensureEasyDev();
  await Promise.resolve().then(() => init_src2());
  let sessionID = flag("session");
  if (has("continue") && !sessionID)
    sessionID = new Store2().listSessions(cwd)[0]?.id;
  await runTui(cwd, { sessionID, model: flag("model"), agent: flag("agent") });
}
async function runPrompt(cwd, prompt) {
  const engine = new Engine(cwd);
  await engine.init();
  const format = flag("format") ?? "text";
  let sessionID = flag("session");
  if (has("continue") && !sessionID)
    sessionID = engine.store.listSessions(cwd)[0]?.id;
  const session = sessionID ? engine.store.getSession(sessionID) : engine.store.createSession(cwd, flag("agent") ?? "build", flag("model"));
  if (!session)
    throw new Error(`Session not found: ${sessionID}`);
  let text = prompt;
  const file = flag("file");
  if (file)
    text += `
<file path="${file}">
${readFileSync14(resolve5(cwd, file), "utf8")}
</file>`;
  if (text.startsWith("/")) {
    const [name, ...rest] = text.slice(1).split(/\s+/);
    const custom = loadCommands2(cwd, engine.config).find((c) => c.name === name);
    if (custom)
      text = await expandCommand2(custom, rest.join(" "), cwd);
  }
  const events = [];
  const result = await engine.prompt(session.id, text, {
    model: flag("model"),
    agent: flag("agent"),
    auto: has("auto") || !process.stdin.isTTY,
    ask: async (tool, target, detail) => {
      if (detail)
        printDiff(detail);
      process.stderr.write(`Allow ${tool} ${target}? [y/a/n] `);
      for await (const line of console)
        return line.toLowerCase().startsWith("a") ? "always" : line.toLowerCase().startsWith("y") ? "once" : "reject";
      return "reject";
    },
    onEvent: (e) => {
      events.push(e);
      if (format === "text" && e.type === "message.token")
        process.stdout.write(String(e.data.token));
      if (format === "text" && e.type === "tool.called")
        process.stderr.write(`
\u2699 ${e.data.name}
`);
    }
  });
  if (has("share"))
    console.error(`Share: /share/${engine.store.share(session.id)}`);
  if (format === "json")
    console.log(JSON.stringify({ sessionID: session.id, content: result.content, cost: result.session.cost, events }, null, 2));
  else if (!result.content)
    console.log("(no text reply)");
  else
    console.log();
  engine.close();
}
async function acp(cwd) {
  const engine = new Engine(cwd);
  await engine.init();
  for await (const line of console) {
    if (!line.trim())
      continue;
    const rpc = JSON.parse(line);
    const reply = (result) => console.log(JSON.stringify({ jsonrpc: "2.0", id: rpc.id, result }));
    if (rpc.method === "initialize")
      reply({ protocolVersion: 1, agentCapabilities: { loadSession: true }, agentInfo: { name: "easydev", version: VERSION } });
    else if (rpc.method === "session/new")
      reply({ sessionId: engine.store.createSession(cwd).id });
    else if (rpc.method === "session/prompt") {
      const parts = rpc.params?.prompt ?? [];
      const result = await engine.prompt(String(rpc.params?.sessionId), parts.map((p) => p.text ?? "").join(`
`), {
        auto: true,
        onEvent: (e) => {
          if (e.type === "message.token")
            console.log(JSON.stringify({ jsonrpc: "2.0", method: "session/update", params: { sessionId: e.sessionID, update: { sessionUpdate: "agent_message_chunk", content: { type: "text", text: e.data.token } } } }));
        }
      });
      reply({ stopReason: "end_turn", content: result.content });
    } else
      console.log(JSON.stringify({ jsonrpc: "2.0", id: rpc.id, error: { code: -32601, message: `method not found: ${rpc.method}` } }));
  }
}
var GITHUB_WORKFLOW = `name: easydev
on:
  issue_comment:
    types: [created]
  pull_request_review_comment:
    types: [created]
permissions:
  contents: write
  pull-requests: write
  issues: write
jobs:
  easydev:
    if: contains(github.event.comment.body, '/easydev') || contains(github.event.comment.body, '/ed')
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: oven-sh/setup-bun@v2
      - name: Install Easy Dev
        run: bun install -g easydev || curl -fsSL https://easydev.dev/install | bash
      - name: Run agent
        env:
          ANTHROPIC_API_KEY: \${{ secrets.ANTHROPIC_API_KEY }}
          OPENAI_API_KEY: \${{ secrets.OPENAI_API_KEY }}
          EASYDEV_GITHUB_PROMPT: \${{ github.event.comment.body }}
        run: easydev github run --auto
`;
var __isMain = /(^|[\\/])(easydev|ed|cli)(\.(ts|cjs|mjs|js))?$/.test(process.argv[1] ?? "");
if (__isMain) {
  main().catch((e) => {
    console.error(`Error: ${e.message}`);
    process.exit(1);
  });
}
export {
  VERSION,
  configDir2 as configDir
};
