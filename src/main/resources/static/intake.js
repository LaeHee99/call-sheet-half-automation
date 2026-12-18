'use strict';

const form = document.getElementById('registration');
const submit = document.getElementById('submit');
const result = document.getElementById('result');
const mode = document.getElementById('mode');
const exitButton = document.getElementById('exit');
const connectLink = document.getElementById('google-connect');
const checkSheet = document.getElementById('check-sheet');
const candidateId = document.getElementById('candidate-id');
const choiceSlots = new Map([...form.querySelectorAll('[data-choice-field]')]
  .map(slot => [slot.dataset.choiceField, slot]));



let registrationAllowed = false;
let submitting = false;
let checkingSheet = false;
let formRevision = 0;
let runId;
const owner = document.getElementById('owner');

const ownerStorageKey = 'half-auto-call-sheet.owner';

function rememberOwner(value) {
  try {
    localStorage.setItem(ownerStorageKey, JSON.stringify({runId, value}));
  } catch {
    // 브라우저 저장 공간이 차단돼도 현재 화면에서 입력한 담당자는 유지된다.
  }
}

function restoreOwner() {
  try {
    const saved = JSON.parse(localStorage.getItem(ownerStorageKey));
    if (saved?.runId !== runId) {
      localStorage.removeItem(ownerStorageKey);
      return;
    }
    if (typeof saved.value === 'string') owner.value = saved.value;
  } catch {
    // 저장 공간을 사용할 수 없는 환경에서는 화면에서 담당자를 다시 입력한다.
  }
}

function updateSubmit() {
  submit.disabled = submitting || checkingSheet || !registrationAllowed;
  checkSheet.disabled = submitting || checkingSheet || !registrationAllowed;
  exitButton.disabled = submitting;
  submit.textContent = submitting ? '등록 중…' : '1차 상담 등록';
}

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
  const container = choiceSlots.get(field.key);
  if (!container) return;
  if (field.maxLength > 0) {
    const label = document.createElement('label');
    label.htmlFor = field.key;
    label.textContent = field.label;
    const input = document.createElement(field.maxLength === 100 ? 'textarea' : 'input');
    if (input instanceof HTMLTextAreaElement) input.rows = 3;
    else input.type = 'text';
    input.id = field.key;
    input.name = field.key;
    input.maxLength = field.maxLength;
    input.placeholder = field.maxLength + '자 이내';
    input.setAttribute('aria-describedby', 'error-' + field.key);
    const error = document.createElement('p');
    error.id = 'error-' + field.key;
    error.className = 'field-error';
    error.dataset.error = field.key;
    container.append(label, input, error);
    return;
  }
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
  container.append(section);
}

const recordText = document.getElementById('record-text');
const recordState = document.getElementById('record-state');
const copyRecord = document.getElementById('copy-record');
const copyResult = document.getElementById('copy-result');
const callDetails = [...form.querySelectorAll('[data-call-field]')];

function callRecord(values) {
  const details = Object.fromEntries(callDetails.map(input => [input.dataset.callField, input.value.trim()]));
  // 시작 시기는 앞서 확인한 GA 매칭 시점에만 사용한다. 참여 의사를 따로 추정하지 않는다.
  const start = values.get('start');
  const match = start === '바로' ? '바로 가능' : start;
  const conditions = [values.get('conditions')?.trim(), values.get('considerations')?.trim()]
    .filter(Boolean).join(' / ');
  const rows = [
    ['기대 수익', details.earnings || values.get('earnings')],
    ['근무가능', values.get('hours')],
    ['참여의사', details.willingness],
    ['자격증 유무', values.get('license')],
    ['조건', conditions],
    ['GA 매칭', details.matching || match],
    ['통화 가능 시간대', values.get('phone')],
    ['미팅 가능 시간대', values.get('meeting')],
    ['이동 가능 범위', values.get('area')],
    ['특이사항', values.get('notes')]
  ];
  return rows.map(([label, value]) => {
    const text = value?.trim().replace(/\s*\n\s*/g, ' / ');
    return '- ' + label + ' : ' + (text || (label === '특이사항' ? '' : '확인 필요'));
  }).join('\n');
}

function showCallRecord(text, label, canCopy) {
  recordText.value = text;
  recordState.textContent = label;
  copyRecord.disabled = !canCopy;
  copyResult.textContent = '';
}

function refreshCallRecord() {
  const values = new FormData(form);
  const hasInput = [...values].some(([key, value]) => key !== 'owner' && value.trim())
    || callDetails.some(input => input.value.trim());
  showCallRecord(callRecord(values), hasInput ? '현재 입력 중인 통화 기록' : '입력한 내용으로 통화 기록을 만듭니다.', hasInput);
}

copyRecord.addEventListener('click', async () => {
  try {
    await navigator.clipboard.writeText(recordText.value);
    copyResult.textContent = '통화 기록을 복사했습니다.';
  } catch {
    recordText.focus();
    recordText.select();
    copyResult.textContent = '자동 복사가 차단됐습니다. 선택된 내용을 Ctrl+C 또는 ⌘C로 복사해 주세요.';
  }
});

form.addEventListener('input', event => {
  formRevision += 1;
  if (event.target === owner) rememberOwner(owner.value);
  if (event.target.name) fieldMessage(event.target.name, '');
  refreshCallRecord();
});
refreshCallRecord();

form.addEventListener('submit', async event => {
  event.preventDefault();
  if (submit.disabled) return;
  clearErrors();
  const values = new FormData(form);
  // 세부 입력은 name이 없어 명부 등록 요청에 섞이지 않는다.
  const submittedRecord = callRecord(values);
  const submittedRevision = formRevision;
  const {candidateId: candidate, notes, conditions, ...selections} = Object.fromEntries(values);
  submitting = true;
  updateSubmit();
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
      if (submittedRevision === formRevision) {
        const ownerName = owner.value;
        form.reset();
        owner.value = ownerName;
        showCallRecord(submittedRecord, '방금 등록한 후보자 ' + candidate + '의 통화 기록', true);
        candidateId.focus();
      }
    } else if (request.status === 401) {
      registrationAllowed = false;
      mode.textContent = '계정 연결 필요';
      showResult(response.message ?? '구글 계정을 연결해 주세요.', 'error');
    } else if (request.status === 409) {
      showResult('이미 등록된 후보자입니다 · ' + response.rowNumber + '행', 'error');
    } else {
      for (const [key, message] of Object.entries(response.fields ?? {})) fieldMessage(key, message);
      showResult(response.message ?? '등록에 실패했습니다. 입력 내용을 유지했습니다.', 'error');
    }
  } catch {
    showResult('프로그램 연결을 확인해 주세요. 입력 내용은 유지됩니다.', 'error');
  } finally {
    submitting = false;
    updateSubmit();
  }
});

async function refreshGoogleSession() {
  try {
    const response = await fetch('./api/google/session', {cache: 'no-store'});
    if (!response.ok) throw new Error('Could not check session');
    const session = await response.json();
    connectLink.hidden = !session.configured || !session.loginRequired;
    checkSheet.hidden = !session.connected || !session.configured;
    connectLink.textContent = session.connected ? '다른 계정 연결' : '구글 계정 연결';
    mode.textContent = session.connected
      ? (session.loginRequired ? '구글 시트 연결됨' : '서비스 계정 설정됨')
      : session.configured ? '계정 연결 필요' : '구글 시트 설정 필요';
    registrationAllowed = session.configured && session.connected;
  } catch {
    registrationAllowed = false;
    mode.textContent = '연결 확인 실패';
  }
  updateSubmit();
}

checkSheet.addEventListener('click', async () => {
  if (checkSheet.disabled) return;
  checkingSheet = true;
  checkSheet.textContent = '확인 중…';
  updateSubmit();
  showResult('');
  try {
    const response = await fetch('./api/google/check', {cache: 'no-store'});
    const body = await response.json().catch(() => ({}));
    if (response.status === 401) await refreshGoogleSession();
    if (response.ok && body.readable) {
      showResult('시트 읽기 연결과 5행 머리글을 확인했습니다.');
    } else {
      showResult(body.message ?? '시트 연결을 확인하지 못했습니다.', 'error');
    }
  } catch {
    showResult('시트 연결을 확인하지 못했습니다.', 'error');
  } finally {
    checkingSheet = false;
    checkSheet.textContent = '시트 연결 확인';
    updateSubmit();
  }
});

exitButton.addEventListener('click', async () => {
  const dirty = candidateId.value || form.querySelector('input:checked') || form.conditions.value || form.notes.value
    || callDetails.some(input => input.value.trim());
  if (dirty && !window.confirm('입력 중인 내용이 있습니다. 프로그램을 종료할까요?')) return;
  try {
    const response = await fetch('./api/desktop/shutdown', {
      method: 'POST', headers: {'Content-Type': 'application/json'}, body: '{}'
    });
    if (!response.ok) throw new Error('Could not stop the program');
    registrationAllowed = false;
    updateSubmit();
    exitButton.disabled = true;
    showResult('프로그램을 종료했습니다. 이 탭을 닫아도 됩니다.');
  } catch {
    showResult('프로그램을 종료하지 못했습니다.', 'error');
  }
});

async function initialize() {
  try {
    const response = await fetch('./api/candidates/options', {cache: 'no-store'});
    if (!response.ok) throw new Error('Could not load options');
    const options = await response.json();
    exitButton.hidden = !options.desktop;
    runId = options.runId;
    for (const field of options.fields) {
      if (field.key === 'owner') {
        const suggestions = document.getElementById('owner-suggestions');
        for (const name of field.choices) {
          const option = document.createElement('option');
          option.value = name;
          suggestions.append(option);
        }
      } else {
        renderField(field);
      }
    }
    restoreOwner();
    if (options.mode === 'demo') {
      mode.textContent = '연습 모드';
      registrationAllowed = true;
      updateSubmit();
      return;
    }
    await refreshGoogleSession();
    window.addEventListener('focus', refreshGoogleSession);
    const authResult = new URLSearchParams(location.search).get('google');
    if (authResult) {
      history.replaceState(null, '', location.pathname);
      if (authResult === 'connected' && registrationAllowed) {
        showResult('구글 계정을 연결했습니다. 기존 입력 화면에서 계속할 수 있습니다.');
      } else {
        showResult('구글 계정 연결을 완료하지 못했습니다. 다시 연결해 주세요.', 'error');
      }
    }
  } catch {
    mode.textContent = '연결 실패';
    showResult('선택지를 불러올 수 없습니다. 프로그램을 확인하고 새로고침해 주세요.', 'error');
  }
}

initialize();
