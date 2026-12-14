import { FormControl } from '@angular/forms';
import { githubUrl, githubUsername, githubValue, isGithubUsername, toGithubUsername } from './github';

describe('github', () => {
  it('turns a pasted profile link into the username', () => {
    expect(toGithubUsername('https://github.com/octo-cat')).toBe('octo-cat');
    expect(toGithubUsername('  github.com/octocat/ ')).toBe('octocat');
    expect(toGithubUsername('https://www.github.com/OctoCat?tab=repositories')).toBe('OctoCat');
    expect(toGithubUsername('@octocat')).toBe('octocat');
    expect(toGithubUsername('octocat')).toBe('octocat');
  });

  it('follows the username rules of GitHub', () => {
    expect(isGithubUsername('a')).toBe(true);
    expect(isGithubUsername('octo-cat-42')).toBe(true);
    expect(isGithubUsername('-octocat')).toBe(false);
    expect(isGithubUsername('octocat-')).toBe(false);
    expect(isGithubUsername('octo--cat')).toBe(false);
    expect(isGithubUsername('octo_cat')).toBe(false);
    expect(isGithubUsername('a'.repeat(40))).toBe(false);
  });

  it('validates the field and leaves an empty one alone', () => {
    expect(githubUsername(new FormControl(''))).toBeNull();
    expect(githubUsername(new FormControl('https://github.com/octocat'))).toBeNull();
    expect(githubUsername(new FormControl('https://gitlab.com/octocat'))).toEqual({ github: true });
    expect(githubUsername(new FormControl('octo cat'))).toEqual({ github: true });
  });

  it('sends the plain username or nothing', () => {
    expect(githubValue(' https://github.com/octocat ')).toBe('octocat');
    expect(githubValue('  ')).toBeNull();
    expect(githubUrl('octocat')).toBe('https://github.com/octocat');
  });
});
