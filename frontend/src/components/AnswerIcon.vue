<script setup>
defineProps({name: {type: String, required: true}});
</script>

<template>
    <svg class="answer-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7"
        stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" focusable="false">
        <template v-if="name === 'like'">
            <path d="M7 10v10H4a1 1 0 0 1-1-1v-8a1 1 0 0 1 1-1z"/>
            <path d="M7 10l4-5a2 2 0 0 1 3.5 1.8L14 10h5a2 2 0 0 1 2 2.3l-.9 5.8a2 2 0 0 1-2 1.9H7"/>
        </template>
        <path v-else-if="name === 'feedback'" d="M5 5h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-7l-5 4v-4H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zm2 5h10m-10 3h6"/>
        <path v-else-if="name === 'retry'" d="M19 10a7 7 0 0 0-12-4L4 9m0 0V4m0 5h5m-4 5a7 7 0 0 0 12 4l3-3m0 0v5m0-5h-5"/>
        <template v-else-if="name === 'copy'">
            <rect x="8" y="8" width="12" height="12" rx="2"/>
            <path d="M16 8V6a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v8a2 2 0 0 0 2 2h2"/>
        </template>
        <template v-else-if="name === 'share'">
            <path d="M12 15V3m-4 4 4-4 4 4"/>
            <path d="M7 11H5a2 2 0 0 0-2 2v5a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-5a2 2 0 0 0-2-2h-2"/>
        </template>
        <path v-else-if="name === 'check'" d="m5 12 4 4L19 6"/>
        <path v-else-if="name === 'back'" d="m14 7-5 5 5 5"/>
        <path v-else-if="name === 'next'" d="m10 7 5 5-5 5"/>
    </svg>
</template>
