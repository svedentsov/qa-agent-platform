import { useEffect, useRef } from 'react';
import * as THREE from 'three';
import { EffectComposer } from 'three/examples/jsm/postprocessing/EffectComposer.js';
import { RenderPass } from 'three/examples/jsm/postprocessing/RenderPass.js';
import { ShaderPass } from 'three/examples/jsm/postprocessing/ShaderPass.js';
import { UnrealBloomPass } from 'three/examples/jsm/postprocessing/UnrealBloomPass.js';
import { FXAAShader } from 'three/examples/jsm/shaders/FXAAShader.js';
import styles from './QualityTarget3D.module.css';

const TAU = Math.PI * 2;
const ORANGE = 0xff4d00;
const DARK_BACKGROUND = 0x080808;
const LIGHT_BACKGROUND = 0xf8faff;
// Keep the number of independently animated shards bounded; the denser source
// geometry below supplies the extra visible wireframe polygons without turning
// every triangle into a separate WebGL draw call.
const FRAGMENT_SCALE = 12;
const IDLE_ROTATION_PERIOD_SECONDS = 38;
const OUTER_RING_ROTATION_PERIOD_SECONDS = 72;
const INNER_RING_ROTATION_PERIOD_SECONDS = 58;
const RING_GLOW_PULSE_PERIOD_SECONDS = 4.8;
const ANIMATION_FPS = 60;
const ANIMATION_FRAME_INTERVAL_MS = 1_000 / ANIMATION_FPS;
const TARGET_VIEWPORT_NUDGE_X = 0.58;
const AMBIENT_WAVE_MIN_INTERVAL_SECONDS = 2.8;
const AMBIENT_WAVE_MAX_INTERVAL_SECONDS = 8.5;
const AMBIENT_BREATH_MIN_DURATION_SECONDS = 0.65;
const AMBIENT_BREATH_MAX_DURATION_SECONDS = 1.35;
const AMBIENT_BREATH_MAX_STAGGER_SECONDS = 1.6;
const AMBIENT_BREATH_MIN_COUNT = 1;
const AMBIENT_BREATH_MAX_COUNT = 3;

const TARGET_STORY_POSITIONS = {
  control: { x: -0.15, y: 0 },
  agents: { x: 0.82, y: 0 },
  testing: { x: -1.2, y: 0.15 },
} as const;

const AGENTS_TARGET_ROTATION = {
  x: Math.PI * 0.28,
  y: -Math.PI * 0.36,
  z: Math.PI * 0.2,
} as const;

const BASE_TARGET_ROTATION_Y = 0.24;

const CODEPEN_DEFAULTS = {
  bloomStrength: 0.7,
  bloomRadius: 0.4,
  bloomThreshold: 0.65,
  hoverRadius: 0.75,
  liftDistance: 0.28,
  liftSpeedUp: 0.15,
  liftSpeedDown: 0.06,
  shrink: 0.99,
} as const;

type FragmentTemplate = {
  geometry: THREE.BufferGeometry;
  center: THREE.Vector3;
  normal: THREE.Vector3;
  rotationAxis: THREE.Vector3;
  maxAngle: number;
};

type FragmentState = FragmentTemplate & {
  mesh: THREE.Mesh<THREE.BufferGeometry, THREE.MeshStandardMaterial>;
  shellIndex: number;
  lift: number;
};

type ShellPart = {
  pivot: THREE.Group;
};

type TargetPieceOptions = {
  parent?: THREE.Object3D;
  scale?: THREE.Vector3;
  material?: THREE.MeshStandardMaterial;
  wireMaterial?: THREE.ShaderMaterial;
};

type AmbientBreath = {
  shellIndex: number;
  point: THREE.Vector3;
  startsAt: number;
  duration: number;
  radius: number;
  strength: number;
};

type TargetGeometry = {
  geometry: THREE.BufferGeometry;
  wireGeometry: THREE.BufferGeometry;
  fragmentTemplates: FragmentTemplate[];
};

type FragmentCell = {
  seed: [number, number];
  triangles: number[];
};

const pseudoRandom = (seed: number): number => {
  const value = Math.sin(seed * 12.9898 + 78.233) * 43_758.5453;
  return value - Math.floor(value);
};

const hash2 = (x: number, y: number): [number, number] => {
  const first = Math.sin(x * 127.1 + y * 311.7) * 43_758.5453;
  const second = Math.sin(x * 269.5 + y * 183.3) * 43_758.5453;
  return [first - Math.floor(first), second - Math.floor(second)];
};

const findCellSeed = (u: number, v: number): [number, number] => {
  const gridX = Math.floor(u * FRAGMENT_SCALE);
  const gridY = Math.floor(v * FRAGMENT_SCALE);
  const localX = u * FRAGMENT_SCALE - gridX;
  const localY = v * FRAGMENT_SCALE - gridY;
  let minimumDistance = Number.POSITIVE_INFINITY;
  let bestX = gridX;
  let bestY = gridY;

  for (let y = -2; y <= 2; y += 1) {
    for (let x = -2; x <= 2; x += 1) {
      const offset = hash2(gridX + x, gridY + y);
      const deltaX = x + offset[0] - localX;
      const deltaY = y + offset[1] - localY;
      const distance = deltaX * deltaX + deltaY * deltaY;
      if (distance < minimumDistance) {
        minimumDistance = distance;
        bestX = gridX + x + offset[0];
        bestY = gridY + y + offset[1];
      }
    }
  }
  return [bestX / FRAGMENT_SCALE, bestY / FRAGMENT_SCALE];
};

const smoothstep = (minimum: number, maximum: number, value: number): number => {
  const normalized = THREE.MathUtils.clamp((value - minimum) / (maximum - minimum), 0, 1);
  return normalized * normalized * (3 - 2 * normalized);
};

const outwardPulseAt = (progress: number, startsAt: number, duration: number): number => {
  const phase = (progress - startsAt + 1) % 1;
  if (phase >= duration) return 0;
  const envelope = Math.sin(Math.PI * phase / duration);
  return envelope * envelope;
};

const addBarycentricCoordinates = (geometry: THREE.BufferGeometry): THREE.BufferGeometry => {
  const nonIndexed = geometry.index ? geometry.toNonIndexed() : geometry.clone();
  const count = nonIndexed.getAttribute('position').count;
  const barycentric = new Float32Array(count * 3);
  for (let index = 0; index < count; index += 3) {
    barycentric[index * 3] = 1;
    barycentric[(index + 1) * 3 + 1] = 1;
    barycentric[(index + 2) * 3 + 2] = 1;
  }
  nonIndexed.setAttribute('barycentric', new THREE.BufferAttribute(barycentric, 3));
  return nonIndexed;
};

const createFragmentTemplates = (geometry: THREE.BufferGeometry): FragmentTemplate[] => {
  const nonIndexed = geometry.index ? geometry.toNonIndexed() : geometry.clone();
  const positions = nonIndexed.getAttribute('position') as THREE.BufferAttribute;
  const normals = nonIndexed.getAttribute('normal') as THREE.BufferAttribute;
  const uvs = nonIndexed.getAttribute('uv') as THREE.BufferAttribute;
  const triangleCount = positions.count / 3;
  const cells = new Map<string, FragmentCell>();

  for (let triangle = 0; triangle < triangleCount; triangle += 1) {
    const vertex = triangle * 3;
    const u = (uvs.getX(vertex) + uvs.getX(vertex + 1) + uvs.getX(vertex + 2)) / 3;
    const v = (uvs.getY(vertex) + uvs.getY(vertex + 1) + uvs.getY(vertex + 2)) / 3;
    const seed = findCellSeed(u, v);
    const key = `${seed[0].toFixed(9)}_${seed[1].toFixed(9)}`;
    const cell = cells.get(key);
    if (cell) cell.triangles.push(triangle);
    else cells.set(key, { seed, triangles: [triangle] });
  }

  const templates: FragmentTemplate[] = [];
  cells.forEach(({ seed, triangles }) => {
    if (triangles.length === 0) return;
    const center = new THREE.Vector3();
    const normal = new THREE.Vector3();
    let sampleCount = 0;
    triangles.forEach((triangle) => {
      for (let corner = 0; corner < 3; corner += 1) {
        const source = triangle * 3 + corner;
        center.x += positions.getX(source);
        center.y += positions.getY(source);
        center.z += positions.getZ(source);
        normal.x += normals.getX(source);
        normal.y += normals.getY(source);
        normal.z += normals.getZ(source);
        sampleCount += 1;
      }
    });
    center.multiplyScalar(1 / sampleCount);
    normal.normalize();

    const vertexCount = triangles.length * 3;
    const fragmentPositions = new Float32Array(vertexCount * 3);
    const fragmentNormals = new Float32Array(vertexCount * 3);
    const fragmentUvs = new Float32Array(vertexCount * 2);
    let targetVertex = 0;
    triangles.forEach((triangle) => {
      for (let corner = 0; corner < 3; corner += 1) {
        const source = triangle * 3 + corner;
        fragmentPositions[targetVertex * 3] = (positions.getX(source) - center.x) * CODEPEN_DEFAULTS.shrink;
        fragmentPositions[targetVertex * 3 + 1] = (positions.getY(source) - center.y) * CODEPEN_DEFAULTS.shrink;
        fragmentPositions[targetVertex * 3 + 2] = (positions.getZ(source) - center.z) * CODEPEN_DEFAULTS.shrink;
        fragmentNormals[targetVertex * 3] = normals.getX(source);
        fragmentNormals[targetVertex * 3 + 1] = normals.getY(source);
        fragmentNormals[targetVertex * 3 + 2] = normals.getZ(source);
        fragmentUvs[targetVertex * 2] = uvs.getX(source);
        fragmentUvs[targetVertex * 2 + 1] = uvs.getY(source);
        targetVertex += 1;
      }
    });

    const fragmentGeometry = new THREE.BufferGeometry();
    fragmentGeometry.setAttribute('position', new THREE.BufferAttribute(fragmentPositions, 3));
    fragmentGeometry.setAttribute('normal', new THREE.BufferAttribute(fragmentNormals, 3));
    fragmentGeometry.setAttribute('uv', new THREE.BufferAttribute(fragmentUvs, 2));
    fragmentGeometry.computeBoundingSphere();

    const random = hash2(seed[0] * 137.53, seed[1] * 137.53);
    const up = Math.abs(normal.z) < 0.9 ? new THREE.Vector3(0, 0, 1) : new THREE.Vector3(0, 1, 0);
    const tangent = new THREE.Vector3().crossVectors(normal, up).normalize();
    const bitangent = new THREE.Vector3().crossVectors(normal, tangent);
    const axisAngle = random[0] * TAU;
    const rotationAxis = tangent.multiplyScalar(Math.cos(axisAngle))
      .addScaledVector(bitangent, Math.sin(axisAngle))
      .normalize();

    templates.push({
      geometry: fragmentGeometry,
      center,
      normal,
      rotationAxis,
      maxAngle: 0.7 + random[1] * 0.9,
    });
  });
  nonIndexed.dispose();
  return templates;
};

const createStoneTextures = (lightMode: boolean) => {
  const size = 192;
  const heights = new Float32Array(size * size);
  for (let y = 0; y < size; y += 1) {
    for (let x = 0; x < size; x += 1) {
      const index = y * size + x;
      const fine = pseudoRandom(index + 71);
      const broad = pseudoRandom(Math.floor(x / 12) + Math.floor(y / 12) * 29 + 4_101);
      const ridge = Math.sin(x * 0.11 + Math.sin(y * 0.045) * 3.8) * 0.5 + 0.5;
      heights[index] = fine * 0.24 + broad * 0.46 + ridge * 0.3;
    }
  }

  const makeCanvas = () => {
    const canvas = document.createElement('canvas');
    canvas.width = size;
    canvas.height = size;
    return canvas;
  };
  const diffuseCanvas = makeCanvas();
  const normalCanvas = makeCanvas();
  const roughnessCanvas = makeCanvas();
  const diffuseContext = diffuseCanvas.getContext('2d');
  const normalContext = normalCanvas.getContext('2d');
  const roughnessContext = roughnessCanvas.getContext('2d');

  if (diffuseContext && normalContext && roughnessContext) {
    const diffuseImage = diffuseContext.createImageData(size, size);
    const normalImage = normalContext.createImageData(size, size);
    const roughnessImage = roughnessContext.createImageData(size, size);
    for (let y = 0; y < size; y += 1) {
      for (let x = 0; x < size; x += 1) {
        const index = y * size + x;
        const pixel = index * 4;
        const value = heights[index];
        const stone = lightMode ? 112 + value * 105 : 56 + value * 100;
        diffuseImage.data[pixel] = stone * (lightMode ? 1.02 : 0.92);
        diffuseImage.data[pixel + 1] = stone * (lightMode ? 0.93 : 0.82);
        diffuseImage.data[pixel + 2] = stone * (lightMode ? 0.82 : 0.7);
        diffuseImage.data[pixel + 3] = 255;

        const left = heights[y * size + (x + size - 1) % size];
        const right = heights[y * size + (x + 1) % size];
        const top = heights[((y + size - 1) % size) * size + x];
        const bottom = heights[((y + 1) % size) * size + x];
        const surfaceNormal = new THREE.Vector3((left - right) * 3, (top - bottom) * 3, 1).normalize();
        normalImage.data[pixel] = (surfaceNormal.x * 0.5 + 0.5) * 255;
        normalImage.data[pixel + 1] = (surfaceNormal.y * 0.5 + 0.5) * 255;
        normalImage.data[pixel + 2] = surfaceNormal.z * 255;
        normalImage.data[pixel + 3] = 255;

        const roughness = 202 + (1 - value) * 50;
        roughnessImage.data[pixel] = roughness;
        roughnessImage.data[pixel + 1] = roughness;
        roughnessImage.data[pixel + 2] = roughness;
        roughnessImage.data[pixel + 3] = 255;
      }
    }
    diffuseContext.putImageData(diffuseImage, 0, 0);
    normalContext.putImageData(normalImage, 0, 0);
    roughnessContext.putImageData(roughnessImage, 0, 0);
  }

  const diffuse = new THREE.CanvasTexture(diffuseCanvas);
  const normal = new THREE.CanvasTexture(normalCanvas);
  const roughness = new THREE.CanvasTexture(roughnessCanvas);
  diffuse.colorSpace = THREE.SRGBColorSpace;
  [diffuse, normal, roughness].forEach((texture) => {
    texture.wrapS = THREE.RepeatWrapping;
    texture.wrapT = THREE.RepeatWrapping;
    texture.repeat.set(2, 2);
  });
  return { diffuse, normal, roughness };
};

type QualityTarget3DProps = {
  colorMode?: 'light' | 'dark';
  onCenterClick?: () => void;
};

export const QualityTarget3D = ({ colorMode = 'dark', onCenterClick }: QualityTarget3DProps) => {
  const stageRef = useRef<HTMLDivElement>(null);
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const onCenterClickRef = useRef(onCenterClick);
  const lightMode = colorMode === 'light';

  useEffect(() => {
    onCenterClickRef.current = onCenterClick;
  }, [onCenterClick]);

  useEffect(() => {
    const stage = stageRef.current;
    const canvas = canvasRef.current;
    if (!stage || !canvas) return;
    if (typeof window.WebGLRenderingContext === 'undefined') {
      stage.dataset.webglFailed = 'true';
      return;
    }
    delete stage.dataset.webglFailed;

    let renderer: THREE.WebGLRenderer;
    try {
      renderer = new THREE.WebGLRenderer({
        canvas,
        antialias: true,
        alpha: true,
        powerPreference: 'high-performance',
        stencil: false,
      });
    } catch {
      stage.dataset.webglFailed = 'true';
      return;
    }

    const backgroundColor = lightMode ? LIGHT_BACKGROUND : DARK_BACKGROUND;
    renderer.setClearColor(backgroundColor, 0);
    renderer.outputColorSpace = THREE.SRGBColorSpace;
    renderer.toneMapping = THREE.ACESFilmicToneMapping;
    renderer.toneMappingExposure = lightMode ? 0.86 : 1;

    const scene = new THREE.Scene();
    const camera = new THREE.PerspectiveCamera(45, 1, 0.1, 1_000);
    camera.position.set(0, 0, 7);

    const modelRoot = new THREE.Group();
    const targetIcon = new THREE.Group();
    const outerRingGroup = new THREE.Group();
    const innerRingGroup = new THREE.Group();
    targetIcon.scale.setScalar(0.88);
    targetIcon.rotation.set(-0.12, BASE_TARGET_ROTATION_Y, -0.04);
    targetIcon.add(outerRingGroup, innerRingGroup);
    modelRoot.add(targetIcon);
    scene.add(modelRoot);

    const geometries = new Set<THREE.BufferGeometry>();
    const materials = new Set<THREE.Material>();
    const raycastTargets: THREE.Mesh[] = [];
    const shellParts: ShellPart[] = [];
    const fragments: FragmentState[] = [];
    const stoneTextures = createStoneTextures(lightMode);
    const anisotropy = Math.min(8, renderer.capabilities.getMaxAnisotropy());
    [stoneTextures.diffuse, stoneTextures.normal, stoneTextures.roughness].forEach((texture) => {
      texture.anisotropy = anisotropy;
    });

    const shellMaterial = new THREE.MeshStandardMaterial({
      color: lightMode ? 0xfafafa : 0xffffff,
      map: lightMode ? null : stoneTextures.diffuse,
      normalMap: lightMode ? null : stoneTextures.normal,
      normalScale: new THREE.Vector2(lightMode ? 0 : 0.7, lightMode ? 0 : 0.7),
      roughnessMap: lightMode ? null : stoneTextures.roughness,
      roughness: lightMode ? 0.82 : 1,
      metalness: 0,
      flatShading: lightMode,
      side: THREE.DoubleSide,
    });
    const fragmentSurfaceOffset = lightMode ? 0 : 0.015;
    const createWireMaterial = (intensity: number) => new THREE.ShaderMaterial({
      uniforms: {
        uIntensity: { value: intensity },
        uThemeMix: { value: lightMode ? 1 : 0 },
      },
      vertexShader: /* glsl */ `
          attribute vec3 barycentric;
          varying vec3 vBarycentric;
          void main() {
            vBarycentric = barycentric;
            gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
          }
        `,
      fragmentShader: /* glsl */ `
          varying vec3 vBarycentric;
          uniform float uIntensity;
          uniform float uThemeMix;
          float wireMask(vec3 barycentric, float thickness) {
            vec3 derivative = fwidth(barycentric);
            vec3 antialias = smoothstep(vec3(0.0), derivative * thickness, barycentric);
            return 1.0 - min(antialias.x, min(antialias.y, antialias.z));
          }
          void main() {
            float wire = wireMask(vBarycentric, 1.6);
            vec3 darkShadow = vec3(0.07, 0.01, 0.0);
            vec3 darkOrange = vec3(1.0, 0.28, 0.04) * uIntensity;
            vec3 darkHotEdge = vec3(1.0, 0.8, 0.3) * 2.2 * uIntensity;
            vec3 darkColor = mix(darkShadow, darkOrange, wire);
            darkColor = mix(darkColor, darkHotEdge, wire * 0.55);

            float lightPulse = clamp((uIntensity - 0.9) * 0.55, 0.0, 1.0);
            vec3 lightFace = vec3(1.0, 1.0, 1.0);
            vec3 lightEdge = mix(
              vec3(0.50, 0.54, 0.64),
              vec3(0.36, 0.40, 0.52),
              lightPulse
            );
            vec3 lightColor = mix(lightFace, lightEdge, wire);

            vec3 color = mix(darkColor, lightColor, uThemeMix);
            gl_FragColor = vec4(color, 1.0);
          }
        `,
      side: THREE.DoubleSide,
      toneMapped: false,
    });
    const fixedWireMaterial = createWireMaterial(0.94);
    const outerRingWireMaterial = createWireMaterial(1);
    const innerRingWireMaterial = createWireMaterial(1.15);
    const coreWireMaterial = createWireMaterial(1.3);
    const raycastMaterial = new THREE.MeshBasicMaterial({ visible: false });
    [
      shellMaterial,
      fixedWireMaterial,
      outerRingWireMaterial,
      innerRingWireMaterial,
      coreWireMaterial,
      raycastMaterial,
    ]
      .forEach((material) => materials.add(material));

    const registerTargetGeometry = (geometry: THREE.BufferGeometry): TargetGeometry => {
      const wireGeometry = addBarycentricCoordinates(geometry);
      const fragmentTemplates = createFragmentTemplates(geometry);
      geometries.add(geometry);
      geometries.add(wireGeometry);
      fragmentTemplates.forEach((template) => geometries.add(template.geometry));
      return { geometry, wireGeometry, fragmentTemplates };
    };

    const addTargetPiece = (
      targetGeometry: TargetGeometry,
      position: THREE.Vector3,
      rotation: THREE.Euler,
      options: TargetPieceOptions = {},
    ): number => {
      const {
        parent = targetIcon,
        scale = new THREE.Vector3(1, 1, 1),
        material = shellMaterial,
        wireMaterial = fixedWireMaterial,
      } = options;
      const shellIndex = shellParts.length;
      const pivot = new THREE.Group();
      pivot.position.copy(position);
      pivot.rotation.copy(rotation);
      pivot.scale.copy(scale);
      const wire = new THREE.Mesh(targetGeometry.wireGeometry, wireMaterial);
      wire.scale.setScalar(lightMode ? 1.012 : 1.006);
      pivot.add(wire);

      targetGeometry.fragmentTemplates.forEach((template) => {
        const mesh = new THREE.Mesh(template.geometry, material);
        mesh.position.copy(template.center).addScaledVector(template.normal, fragmentSurfaceOffset);
        pivot.add(mesh);
        fragments.push({ ...template, mesh, shellIndex, lift: 0 });
      });

      const raycastMesh = new THREE.Mesh(targetGeometry.geometry, raycastMaterial);
      raycastMesh.userData.qualityShell = shellIndex;
      pivot.add(raycastMesh);
      raycastTargets.push(raycastMesh);
      parent.add(pivot);
      shellParts.push({ pivot });
      return shellIndex;
    };

    const ringSegmentFill = 0.88;
    const outerStep = TAU / 5;
    const outerArc = outerStep * ringSegmentFill;
    const innerStep = TAU / 3;
    const innerArc = innerStep * ringSegmentFill;
    const outerSegment = registerTargetGeometry(new THREE.TorusGeometry(1.82, 0.17, 6, 28, outerArc));
    const innerSegment = registerTargetGeometry(new THREE.TorusGeometry(0.96, 0.15, 6, 28, innerArc));
    const verticalGuide = registerTargetGeometry(new THREE.BoxGeometry(0.13, 0.78, 0.28, 4, 16, 4));
    const horizontalGuide = registerTargetGeometry(new THREE.BoxGeometry(0.78, 0.13, 0.28, 16, 4, 4));
    const centerBezelGeometry = new THREE.CylinderGeometry(0.31, 0.31, 0.3, 32, 1);
    centerBezelGeometry.rotateX(Math.PI / 2);
    const centerBezel = registerTargetGeometry(centerBezelGeometry);
    const ambientBreathShellIndices: number[] = [];

    for (let index = 0; index < 5; index += 1) {
      ambientBreathShellIndices.push(addTargetPiece(
        outerSegment,
        new THREE.Vector3(0, 0, 0),
        new THREE.Euler(0, 0, -Math.PI / 2 - outerArc / 2 + outerStep * index),
        { parent: outerRingGroup, wireMaterial: outerRingWireMaterial },
      ));
    }
    for (let index = 0; index < 3; index += 1) {
      ambientBreathShellIndices.push(addTargetPiece(
        innerSegment,
        new THREE.Vector3(0, 0, 0.015),
        new THREE.Euler(0, 0, -Math.PI / 2 - innerArc / 2 + innerStep * index),
        { parent: innerRingGroup, wireMaterial: innerRingWireMaterial },
      ));
    }
    const centerShellIndex = addTargetPiece(
      centerBezel,
      new THREE.Vector3(0, 0, 0.02),
      new THREE.Euler(0, 0, 0),
      { wireMaterial: coreWireMaterial },
    );
    addTargetPiece(verticalGuide, new THREE.Vector3(0, 2.48, 0), new THREE.Euler(0, 0, 0));
    addTargetPiece(verticalGuide, new THREE.Vector3(0, -2.48, 0), new THREE.Euler(0, 0, 0));
    addTargetPiece(horizontalGuide, new THREE.Vector3(2.48, 0, 0), new THREE.Euler(0, 0, 0));
    addTargetPiece(horizontalGuide, new THREE.Vector3(-2.48, 0, 0), new THREE.Euler(0, 0, 0));

    const haloGroup = new THREE.Group();
    haloGroup.position.z = -1.05;
    [2.95, 3.35].forEach((radius, index) => {
      const geometry = new THREE.TorusGeometry(radius, index === 0 ? 0.012 : 0.008, 5, 96);
      geometries.add(geometry);
      const material = new THREE.MeshBasicMaterial({
        color: lightMode ? 0xb8c9ed : ORANGE,
        transparent: true,
        opacity: lightMode ? (index === 0 ? 0.14 : 0.07) : (index === 0 ? 0.09 : 0.045),
        depthWrite: false,
        blending: lightMode ? THREE.NormalBlending : THREE.AdditiveBlending,
      });
      materials.add(material);
      haloGroup.add(new THREE.Mesh(geometry, material));
    });
    scene.add(haloGroup);

    const particleGeometry = new THREE.BufferGeometry();
    const particlePositions = new Float32Array(270 * 3);
    for (let index = 0; index < 270; index += 1) {
      particlePositions[index * 3] = (pseudoRandom(index * 3 + 1) - 0.5) * 12;
      particlePositions[index * 3 + 1] = (pseudoRandom(index * 3 + 2) - 0.5) * 9;
      particlePositions[index * 3 + 2] = -0.6 - pseudoRandom(index * 3 + 3) * 3;
    }
    particleGeometry.setAttribute('position', new THREE.BufferAttribute(particlePositions, 3));
    geometries.add(particleGeometry);
    const particleMaterial = new THREE.PointsMaterial({
      color: lightMode ? 0x9fb1d1 : 0x8e4b2b,
      size: 0.025,
      transparent: true,
      opacity: lightMode ? 0.22 : 0.48,
      depthWrite: false,
    });
    materials.add(particleMaterial);
    const particles = new THREE.Points(particleGeometry, particleMaterial);
    scene.add(particles);

    scene.add(new THREE.AmbientLight(0xffffff, lightMode ? 1.15 : 0.35));
    const keyLight = new THREE.DirectionalLight(lightMode ? 0xffe8f2 : 0xfff4e0, lightMode ? 1.25 : 2.8);
    keyLight.position.set(3, 4, 5);
    scene.add(keyLight);
    const fillLight = new THREE.DirectionalLight(lightMode ? 0xdce9ff : 0xaabbff, lightMode ? 0.48 : 0.5);
    fillLight.position.set(-4, -2, -3);
    scene.add(fillLight);

    const composer = new EffectComposer(renderer);
    composer.addPass(new RenderPass(scene, camera));
    if (!lightMode) {
      const bloomPass = new UnrealBloomPass(
        new THREE.Vector2(1, 1),
        CODEPEN_DEFAULTS.bloomStrength,
        CODEPEN_DEFAULTS.bloomRadius,
        CODEPEN_DEFAULTS.bloomThreshold,
      );
      composer.addPass(bloomPass);
    }
    const fxaaPass = new ShaderPass(FXAAShader);
    composer.addPass(fxaaPass);

    const pointer = new THREE.Vector2(-2, -2);
    const raycaster = new THREE.Raycaster();
    const hoverPoint = new THREE.Vector3();
    const localHover = new THREE.Vector3();
    let pointerInside = false;
    let hoveredShell = -1;
    let hoverActive = 0;
    const activeAmbientBreaths: AmbientBreath[] = [];
    let previousAmbientShells: number[] = [];
    let ambientRandomStep = 0;
    const nextAmbientRandom = () => pseudoRandom(9_173 + ambientRandomStep++ * 17.31);
    let nextAmbientWaveAt = AMBIENT_WAVE_MIN_INTERVAL_SECONDS
      + nextAmbientRandom() * (AMBIENT_WAVE_MAX_INTERVAL_SECONDS - AMBIENT_WAVE_MIN_INTERVAL_SECONDS);
    const updatePointer = (event: MouseEvent | PointerEvent) => {
      const bounds = canvas.getBoundingClientRect();
      pointer.set(
        ((event.clientX - bounds.left) / bounds.width) * 2 - 1,
        -((event.clientY - bounds.top) / bounds.height) * 2 + 1,
      );
    };
    const handlePointerMove = (event: PointerEvent) => {
      updatePointer(event);
      pointerInside = true;
    };
    const handlePointerLeave = () => {
      pointerInside = false;
      hoveredShell = -1;
      pointer.set(-2, -2);
      delete canvas.dataset.centerHovered;
    };
    const handleClick = (event: MouseEvent) => {
      if (!onCenterClickRef.current) return;
      updatePointer(event);
      scene.updateMatrixWorld(true);
      raycaster.setFromCamera(pointer, camera);
      const hit = raycaster.intersectObjects(raycastTargets, false)[0];
      const shellIndex = Number(hit?.object.userData.qualityShell ?? -1);
      if (shellIndex === centerShellIndex) onCenterClickRef.current();
    };
    canvas.addEventListener('pointermove', handlePointerMove);
    canvas.addEventListener('pointerleave', handlePointerLeave);
    canvas.addEventListener('click', handleClick);

    const scrollRoot = stage.closest<HTMLElement>('[data-auth-scroll]');
    const landing = scrollRoot?.querySelector<HTMLElement>('[data-quality-landing]') ?? null;
    let scrollProgress = 0;
    let modelViewportOffsetX = 0;
    const updateScrollProgress = () => {
      if (!scrollRoot || !landing) return;
      const travel = Math.max(1, landing.offsetHeight - scrollRoot.clientHeight);
      scrollProgress = THREE.MathUtils.clamp((scrollRoot.scrollTop - landing.offsetTop) / travel, 0, 1);
    };
    scrollRoot?.addEventListener('scroll', updateScrollProgress, { passive: true });
    updateScrollProgress();

    const resize = () => {
      const width = Math.max(1, stage.clientWidth);
      const height = Math.max(1, stage.clientHeight);
      const pixelRatio = Math.min(window.devicePixelRatio || 1, 2);
      renderer.setPixelRatio(pixelRatio);
      renderer.setSize(width, height, false);
      composer.setPixelRatio(pixelRatio);
      composer.setSize(width, height);
      fxaaPass.material.uniforms.resolution.value.set(
        1 / (width * pixelRatio),
        1 / (height * pixelRatio),
      );
      camera.aspect = width / height;
      camera.position.z = camera.aspect < 0.72 ? 8.7 : 7;
      camera.updateProjectionMatrix();
      const landingWidth = Math.min(width, Math.max(1, landing?.clientWidth ?? width));
      const visibleHeightAtModel = 2
        * Math.tan(THREE.MathUtils.degToRad(camera.fov) / 2)
        * camera.position.z;
      const visibleWidthAtModel = visibleHeightAtModel * camera.aspect;
      modelViewportOffsetX = (landingWidth / width - 1) * visibleWidthAtModel / 2
        + TARGET_VIEWPORT_NUDGE_X;
      haloGroup.position.x = modelViewportOffsetX;
      updateScrollProgress();
    };
    const resizeObserver = new ResizeObserver(resize);
    resizeObserver.observe(stage);
    resize();

    const clock = new THREE.Clock();
    const prefersReducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    const scrollTargetPosition = new THREE.Vector3();
    const scrollTargetRotation = new THREE.Euler();
    let animationFrame = 0;
    let lastRenderedAt = window.performance.now() - ANIMATION_FRAME_INTERVAL_MS;
    const animate = (timestamp: number) => {
      animationFrame = window.requestAnimationFrame(animate);
      const frameElapsed = timestamp - lastRenderedAt;
      if (frameElapsed + 0.1 < ANIMATION_FRAME_INTERVAL_MS) return;
      lastRenderedAt = timestamp - (frameElapsed % ANIMATION_FRAME_INTERVAL_MS);

      const delta = Math.min(clock.getDelta(), 0.05);
      const elapsed = clock.elapsedTime;
      const entrance = prefersReducedMotion ? 1 : THREE.MathUtils.clamp(elapsed / 2.4, 0, 1);
      const entranceEase = 1 - (1 - entrance) ** 3;

      if (scrollProgress <= 0.5) {
        const progress = smoothstep(0, 1, scrollProgress * 2);
        scrollTargetPosition.set(
          modelViewportOffsetX
            + THREE.MathUtils.lerp(TARGET_STORY_POSITIONS.control.x, TARGET_STORY_POSITIONS.agents.x, progress),
          THREE.MathUtils.lerp(TARGET_STORY_POSITIONS.control.y, TARGET_STORY_POSITIONS.agents.y, progress),
          0,
        );
        scrollTargetRotation.set(
          THREE.MathUtils.lerp(0.15, AGENTS_TARGET_ROTATION.x, progress),
          THREE.MathUtils.lerp(0, AGENTS_TARGET_ROTATION.y, progress),
          THREE.MathUtils.lerp(0, AGENTS_TARGET_ROTATION.z, progress),
        );
      } else {
        const progress = smoothstep(0, 1, (scrollProgress - 0.5) * 2);
        scrollTargetPosition.set(
          modelViewportOffsetX
            + THREE.MathUtils.lerp(TARGET_STORY_POSITIONS.agents.x, TARGET_STORY_POSITIONS.testing.x, progress),
          THREE.MathUtils.lerp(TARGET_STORY_POSITIONS.agents.y, TARGET_STORY_POSITIONS.testing.y, progress),
          0,
        );
        scrollTargetRotation.set(
          THREE.MathUtils.lerp(AGENTS_TARGET_ROTATION.x, -Math.PI * 0.5, progress),
          THREE.MathUtils.lerp(AGENTS_TARGET_ROTATION.y, Math.PI * 0.6, progress),
          THREE.MathUtils.lerp(AGENTS_TARGET_ROTATION.z, -Math.PI * 0.25, progress),
        );
      }

      if (entrance < 1 && scrollProgress < 0.02) {
        modelRoot.position.set(
          modelViewportOffsetX + TARGET_STORY_POSITIONS.control.x,
          -2 * (1 - entranceEase),
          0,
        );
        modelRoot.rotation.set(0.15, -Math.PI * (1 - entranceEase), 0);
      } else {
        const scrub = prefersReducedMotion ? 1 : 1 - Math.exp(-delta * 2.4);
        modelRoot.position.lerp(scrollTargetPosition, scrub);
        modelRoot.rotation.x = THREE.MathUtils.lerp(modelRoot.rotation.x, scrollTargetRotation.x, scrub);
        modelRoot.rotation.y = THREE.MathUtils.lerp(modelRoot.rotation.y, scrollTargetRotation.y, scrub);
        modelRoot.rotation.z = THREE.MathUtils.lerp(modelRoot.rotation.z, scrollTargetRotation.z, scrub);
      }
      if (!prefersReducedMotion) {
        if (scrollProgress < 0.02) {
          targetIcon.rotation.y += delta * TAU / IDLE_ROTATION_PERIOD_SECONDS;
        } else {
          const angleToBase = Math.atan2(
            Math.sin(BASE_TARGET_ROTATION_Y - targetIcon.rotation.y),
            Math.cos(BASE_TARGET_ROTATION_Y - targetIcon.rotation.y),
          );
          targetIcon.rotation.y += angleToBase * (1 - Math.exp(-delta * 3));
        }
        outerRingGroup.rotation.z += delta * TAU / OUTER_RING_ROTATION_PERIOD_SECONDS;
        innerRingGroup.rotation.z -= delta * TAU / INNER_RING_ROTATION_PERIOD_SECONDS;
      }

      const glowPulseProgress = (elapsed % RING_GLOW_PULSE_PERIOD_SECONDS)
        / RING_GLOW_PULSE_PERIOD_SECONDS;
      const coreGlowPulse = outwardPulseAt(glowPulseProgress, 0, 0.34);
      const innerGlowPulse = outwardPulseAt(glowPulseProgress, 0.12, 0.34);
      const outerGlowPulse = outwardPulseAt(glowPulseProgress, 0.27, 0.36);
      coreWireMaterial.uniforms.uIntensity.value = 1.18 + coreGlowPulse * 0.92;
      innerRingWireMaterial.uniforms.uIntensity.value = 1.04 + innerGlowPulse * 0.62;
      outerRingWireMaterial.uniforms.uIntensity.value = 0.94 + outerGlowPulse * 0.3;

      scene.updateMatrixWorld(true);
      hoveredShell = -1;
      if (pointerInside) {
        raycaster.setFromCamera(pointer, camera);
        const hit = raycaster.intersectObjects(raycastTargets, false)[0];
        if (hit) {
          const shellIndex = Number(hit.object.userData.qualityShell ?? -1);
          if (shellIndex >= 0 && shellParts[shellIndex]) {
            hoveredShell = shellIndex;
            shellParts[shellIndex].pivot.worldToLocal(localHover.copy(hit.point));
            hoverPoint.copy(localHover);
          }
        }
      }

      if (hoveredShell >= 0) hoverActive = Math.min(hoverActive + delta * 5, 1);
      else hoverActive = Math.max(hoverActive - delta * 2.5, 0);
      if (onCenterClickRef.current && hoveredShell === centerShellIndex) {
        canvas.dataset.centerHovered = 'true';
      } else {
        delete canvas.dataset.centerHovered;
      }

      if (
        !prefersReducedMotion
        && elapsed >= nextAmbientWaveAt
        && ambientBreathShellIndices.length > 0
      ) {
        const maximumCount = Math.min(AMBIENT_BREATH_MAX_COUNT, ambientBreathShellIndices.length);
        const breathCount = Math.min(
          maximumCount,
          AMBIENT_BREATH_MIN_COUNT + Math.floor(
            nextAmbientRandom() * (AMBIENT_BREATH_MAX_COUNT - AMBIENT_BREATH_MIN_COUNT + 1),
          ),
        );
        const availableShells = [...ambientBreathShellIndices];
        const selectedShells: number[] = [];

        for (let index = 0; index < breathCount && availableShells.length > 0; index += 1) {
          const preferredShells = availableShells.filter(
            (shellIndex) => !previousAmbientShells.includes(shellIndex),
          );
          const shellPool = preferredShells.length > 0 ? preferredShells : availableShells;
          const shellIndex = shellPool[Math.min(
            shellPool.length - 1,
            Math.floor(nextAmbientRandom() * shellPool.length),
          )];
          availableShells.splice(availableShells.indexOf(shellIndex), 1);
          selectedShells.push(shellIndex);

          const candidates = fragments.filter((fragment) => fragment.shellIndex === shellIndex);
          const candidate = candidates[Math.min(
            candidates.length - 1,
            Math.floor(nextAmbientRandom() * candidates.length),
          )];
          if (!candidate) continue;

          activeAmbientBreaths.push({
            shellIndex,
            point: candidate.center.clone(),
            startsAt: elapsed + (breathCount > 1 ? nextAmbientRandom() * AMBIENT_BREATH_MAX_STAGGER_SECONDS : 0),
            duration: THREE.MathUtils.lerp(
              AMBIENT_BREATH_MIN_DURATION_SECONDS,
              AMBIENT_BREATH_MAX_DURATION_SECONDS,
              nextAmbientRandom(),
            ),
            radius: THREE.MathUtils.lerp(0.44, 0.86, nextAmbientRandom()),
            strength: THREE.MathUtils.lerp(0.68, 1.42, nextAmbientRandom()),
          });
        }

        previousAmbientShells = selectedShells;
        nextAmbientWaveAt = elapsed
          + AMBIENT_WAVE_MIN_INTERVAL_SECONDS
          + nextAmbientRandom() * (AMBIENT_WAVE_MAX_INTERVAL_SECONDS - AMBIENT_WAVE_MIN_INTERVAL_SECONDS);
      }

      for (let index = activeAmbientBreaths.length - 1; index >= 0; index -= 1) {
        const breath = activeAmbientBreaths[index];
        if (elapsed >= breath.startsAt + breath.duration) activeAmbientBreaths.splice(index, 1);
      }

      fragments.forEach((fragment) => {
        let target = 0;
        if (hoverActive > 0.01 && fragment.shellIndex === hoveredShell) {
          const distance = fragment.center.distanceTo(hoverPoint);
          target = (1 - smoothstep(0.4, CODEPEN_DEFAULTS.hoverRadius, distance)) * hoverActive;
        }
        activeAmbientBreaths.forEach((breath) => {
          if (fragment.shellIndex !== breath.shellIndex || elapsed < breath.startsAt) return;
          const phase = (elapsed - breath.startsAt) / breath.duration;
          if (phase < 0 || phase >= 1) return;
          const breathActive = Math.sin(Math.PI * phase) ** 1.15;
          const distance = fragment.center.distanceTo(breath.point);
          const ambientTarget = (
            1 - smoothstep(0.16, breath.radius, distance)
          ) * breathActive * breath.strength;
          target = Math.max(target, ambientTarget);
        });
        const speed = target > fragment.lift
          ? CODEPEN_DEFAULTS.liftSpeedUp
          : CODEPEN_DEFAULTS.liftSpeedDown;
        fragment.lift = THREE.MathUtils.lerp(fragment.lift, target, speed);
        fragment.mesh.position.copy(fragment.center).addScaledVector(
          fragment.normal,
          fragmentSurfaceOffset + fragment.lift * CODEPEN_DEFAULTS.liftDistance,
        );
        fragment.mesh.quaternion.setFromAxisAngle(fragment.rotationAxis, fragment.lift * fragment.maxAngle);
      });

      haloGroup.rotation.z = -scrollProgress * 0.5;

      composer.render();
    };
    animationFrame = window.requestAnimationFrame(animate);

    return () => {
      window.cancelAnimationFrame(animationFrame);
      resizeObserver.disconnect();
      canvas.removeEventListener('pointermove', handlePointerMove);
      canvas.removeEventListener('pointerleave', handlePointerLeave);
      canvas.removeEventListener('click', handleClick);
      scrollRoot?.removeEventListener('scroll', updateScrollProgress);
      composer.dispose();
      renderer.dispose();
      geometries.forEach((geometry) => geometry.dispose());
      materials.forEach((material) => material.dispose());
      stoneTextures.diffuse.dispose();
      stoneTextures.normal.dispose();
      stoneTextures.roughness.dispose();
    };
  }, [colorMode, lightMode]);

  return (
    <div
      className={styles.stage}
      ref={stageRef}
      data-color-mode={colorMode}
      data-quality-target-3d
      aria-hidden="true"
    >
      <span className={styles.fallback}>
        <span className={styles.fallbackInner} />
        <span className={styles.fallbackAxis} />
        <span className={styles.fallbackDot} />
      </span>
      <canvas className={styles.canvas} ref={canvasRef} tabIndex={-1} />
    </div>
  );
};
