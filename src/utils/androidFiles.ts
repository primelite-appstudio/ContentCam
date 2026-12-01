export interface ProjectSourceFile {
  path: string;
  name: string;
  category: 'Gradle & Manifest' | 'GL & Encoders' | 'Camera, Thermal & MIUI' | 'Compose UI & Service' | 'Resources';
  content: string;
}

const rawModules = import.meta.glob('/REA-ContentCam/**/*', {
  query: '?raw',
  import: 'default',
  eager: true,
}) as Record<string, string>;

function classifyFile(cleanPath: string): ProjectSourceFile['category'] {
  if (
    cleanPath.endsWith('.kts') ||
    cleanPath.endsWith('.properties') ||
    cleanPath.endsWith('.toml') ||
    cleanPath.endsWith('.pro') ||
    cleanPath.endsWith('AndroidManifest.xml') ||
    cleanPath.endsWith('README.md')
  ) {
    return 'Gradle & Manifest';
  }
  if (cleanPath.includes('/gl/') || cleanPath.includes('/encoder/')) {
    return 'GL & Encoders';
  }
  if (
    cleanPath.includes('/camera/') ||
    cleanPath.includes('/thermal/') ||
    cleanPath.includes('/miui/') ||
    cleanPath.includes('/audio/') ||
    cleanPath.includes('/gallery/') ||
    cleanPath.includes('/model/')
  ) {
    return 'Camera, Thermal & MIUI';
  }
  if (cleanPath.includes('/res/')) {
    return 'Resources';
  }
  return 'Compose UI & Service';
}

export const ANDROID_PROJECT_FILES: ProjectSourceFile[] = Object.entries(rawModules)
  .map(([fullPath, content]) => {
    const cleanPath = fullPath.replace(/^\/REA-ContentCam\//, '');
    const parts = cleanPath.split('/');
    return {
      path: cleanPath,
      name: parts[parts.length - 1],
      category: classifyFile(cleanPath),
      content,
    };
  })
  .sort((a, b) => a.path.localeCompare(b.path));
