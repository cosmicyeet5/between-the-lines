// The 3D desk: the real document as sheets of paper. Loaded only when WebGL works; the page is complete without it.
import * as THREE from "./vendor/three.module.min.js";
export function createDeskScene(host, options) { // see the contract in the build notes
  void THREE; void host; void options;
  return { setDocument() {}, showResult() { return Promise.resolve(); }, reset() {}, dispose() {} };
}
