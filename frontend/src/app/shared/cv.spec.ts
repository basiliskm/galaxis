import { MAX_CV_BYTES, cvProblem, fileSize } from './cv';

describe('cvProblem', () => {
  const pdf = (size: number, name = 'cv.pdf', type = 'application/pdf') =>
    new File([new Uint8Array(size)], name, { type });

  it('asks for a file when there is none', () => {
    expect(cvProblem(null)).toBe('apply.chooseFile');
  });

  it('accepts a PDF up to 5 MB', () => {
    expect(cvProblem(pdf(1024))).toBeNull();
    expect(cvProblem(pdf(MAX_CV_BYTES))).toBeNull();
    expect(cvProblem(pdf(10, 'CV.PDF', ''))).toBeNull();
  });

  it('rejects other files and files over 5 MB', () => {
    expect(cvProblem(pdf(10, 'cv.docx', 'application/msword'))).toBe('apply.notPdf');
    expect(cvProblem(pdf(MAX_CV_BYTES + 1))).toBe('apply.tooLarge');
  });
});

describe('fileSize', () => {
  it('shows kilobytes under a megabyte and megabytes above, in the language', () => {
    expect(fileSize(240 * 1024, 'en')).toBe('240 KB');
    expect(fileSize(100, 'en')).toBe('1 KB');
    expect(fileSize(1.25 * 1024 * 1024, 'el')).toBe('1,3 MB');
    expect(fileSize(1.25 * 1024 * 1024, 'en')).toBe('1.3 MB');
  });
});
