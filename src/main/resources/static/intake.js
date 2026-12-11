'use strict';

const form = document.getElementById('registration');
const submit = document.getElementById('submit');
const result = document.getElementById('result');
const mode = document.getElementById('mode');
const candidateId = document.getElementById('candidate-id');
const groupContainers = {
  owner: document.getElementById('owner-fields'),
  consent: document.getElementById('consent-fields')
};
const choices = document.getElementById('choice-fields');

function showResult(text, kind = 'success') {
  result.textContent = text;
  result.dataset.kind = kind;
}

function fieldMessage(key, message) {
  const line = [...form.querySelectorAll('[data-error]')].find(item => item.dataset.error === key);
  const control = form.elements.namedItem(key);
  if (line) line.textContent = message;
  if (control instanceof HTMLElement) {
    if (message) control.setAttribute('aria-invalid', 'true');
    else control.removeAttribute('aria-invalid');
  }
}

function clearErrors() {
  for (const line of form.querySelectorAll('[data-error]')) fieldMessage(line.dataset.error, '');
}

function renderField(field) {
  const section = document.createElement('fieldset');
  const legend = document.createElement('legend');
  legend.textContent = field.label;
  if (field.required) {
    const required = document.createElement('span');
    required.className = 'required';
    required.textContent = '필수';
    legend.append(required);
  }
  const options = document.createElement('div');
  options.className = 'chips';
  for (const choice of field.choices) {
    const chip = document.createElement('label');
    chip.className = 'chip';
    const radio = document.createElement('input');
    radio.type = 'radio';
    radio.name = field.key;
    radio.value = choice;
    radio.required = field.required;
    radio.setAttribute('aria-describedby', 'error-' + field.key);
    const text = document.createElement('span');
    text.textContent = choice;
    chip.append(radio, text);
    options.append(chip);
  }
  const error = document.createElement('p');
  error.className = 'field-error';
  error.id = 'error-' + field.key;
  error.dataset.error = field.key;
  section.append(legend, options, error);
  (groupContainers[field.key] ?? choices).append(section);
}

form.addEventListener('input', event => fieldMessage(event.target.name, ''));

form.addEventListener('submit', async event => {
  event.preventDefault();
  if (submit.disabled) return;
  clearErrors();
  const values = new FormData(form);
  const {candidateId: candidate, notes, conditions, ...selections} = Object.fromEntries(values);
  submit.disabled = true;
  submit.textContent = '등록 중…';
  showResult('');
  try {
    const request = await fetch('./api/candidates', {
      method: 'POST',
      headers: {'Content-Type': 'application/json'},
      body: JSON.stringify({candidateId: candidate, selections, notes, conditions})
    });
    const response = await request.json().catch(() => ({}));
    if (request.status === 201) {
      const prefix = response.mode === 'demo' ? '연습 등록 완료' : '등록 완료';
      showResult(prefix + ' · ' + response.rowNumber + '행');
      form.reset();
      candidateId.focus();
    } else if (request.status === 409) {
      showResult('이미 등록된 후보자입니다 · ' + response.rowNumber + '행', 'error');
    } else {
      for (const [key, message] of Object.entries(response.fields ?? {})) fieldMessage(key, message);
      showResult(response.message ?? '등록에 실패했습니다. 입력 내용을 유지했습니다.', 'error');
    }
  } catch {
    showResult('프로그램 연결을 확인해 주세요. 입력 내용은 유지됩니다.', 'error');
  } finally {
    submit.disabled = false;
    submit.textContent = '1차 상담 등록';
  }
});

async function initialize() {
  try {
    const response = await fetch('./api/candidates/options', {cache: 'no-store'});
    if (!response.ok) throw new Error('Could not load options');
    const options = await response.json();
    for (const field of options.fields) renderField(field);
    mode.textContent = options.mode === 'demo' ? '연습 모드' : '구글 시트';
    submit.disabled = false;
  } catch {
    mode.textContent = '연결 실패';
    showResult('선택지를 불러올 수 없습니다. 프로그램을 확인하고 새로고침해 주세요.', 'error');
  }
}

initialize();
