// Shows a build's log, following it until the build finishes
(async function() {
	const log = document.getElementById('log');
	const decoder = new TextDecoder();
	const initialStatus = log.dataset.status;
	const isFinished = status => status !== 'QUEUED' && status !== 'RUNNING';
	let offset = 0;

	while (true) {
		let status, length;

		try {
			const response = await fetch(log.dataset.url + '?offset=' + offset);

			if (!response.ok) {
				throw new Error('HTTP ' + response.status);
			}

			const bytes = await response.arrayBuffer();
			status = response.headers.get('x-vermin-status');
			length = bytes.byteLength;
			offset += length;

			const atBottom = window.innerHeight + window.scrollY >= document.body.scrollHeight - 50;
			log.append(decoder.decode(bytes, { stream: true }));

			if (atBottom && !isFinished(initialStatus)) {
				window.scrollTo(0, document.body.scrollHeight);
			}
		}
		catch (e) {
			// vermin may be restarting
			await new Promise(resolve => setTimeout(resolve, 3000));
			continue;
		}

		if (length === 0 && isFinished(status)) {
			// The rest of the page shows what the status was when it was rendered
			if (!isFinished(initialStatus)) {
				location.reload();
			}
			return;
		}

		if (length === 0) {
			await new Promise(resolve => setTimeout(resolve, 1000));
		}
	}
})();
